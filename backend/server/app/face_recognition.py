"""Bounded image processing and dimension-specific TFLite inference."""
import hashlib
import io
import math
import os
from functools import lru_cache
from pathlib import Path
from threading import Lock

MAX_UPLOAD_BYTES = 4 * 1024 * 1024
MAX_PIXELS = 4_000_000
LEGACY_MODEL = Path(__file__).resolve().parent.parent.parent.parent / "app/src/main/assets/mobile_face_net.tflite"


class InvalidFace(ValueError):
    pass


class FaceUnavailable(RuntimeError):
    pass


def enrollment_dimension():
    raw = os.getenv("FACE_ENROLL_DIMENSION", "192")
    if raw not in ("192", "512"):
        raise FaceUnavailable("FACE_ENROLL_DIMENSION must be 192 or 512")
    return int(raw)


def match_threshold(dimension):
    raw = os.getenv(f"FACE_MATCH_THRESHOLD_{dimension}", "0.75" if dimension == 192 else "")
    try:
        threshold = float(raw)
    except ValueError as exc:
        raise FaceUnavailable(f"Configure FACE_MATCH_THRESHOLD_{dimension}") from exc
    if not 0 < threshold <= 1:
        raise FaceUnavailable(f"Invalid FACE_MATCH_THRESHOLD_{dimension}")
    return threshold


def decode_image(upload):
    from PIL import Image, ImageOps

    if upload is None:
        raise InvalidFace("Thiếu ảnh khuôn mặt.")
    data = upload.stream.read(MAX_UPLOAD_BYTES + 1)
    if not data or len(data) > MAX_UPLOAD_BYTES:
        raise InvalidFace("Ảnh khuôn mặt phải nhỏ hơn hoặc bằng 4 MB.")
    try:
        with Image.open(io.BytesIO(data), formats=("JPEG", "PNG")) as image:
            if image.width * image.height > MAX_PIXELS or getattr(image, "n_frames", 1) != 1:
                raise InvalidFace("Ảnh khuôn mặt vượt kích thước cho phép.")
            return ImageOps.exif_transpose(image).convert("RGB")
    except (OSError, Image.DecompressionBombError) as exc:
        raise InvalidFace("Ảnh khuôn mặt không hợp lệ.") from exc


def avatar_jpeg(image):
    from PIL import Image

    photo = image.copy()
    photo.thumbnail((384, 384), Image.Resampling.LANCZOS)
    out = io.BytesIO()
    photo.save(out, format="JPEG", quality=82)
    return out.getvalue()


def unit_vector(values, dimension):
    if values is None or len(values) != dimension:
        raise ValueError("Unexpected embedding dimension")
    values = [float(value) for value in values]
    length = math.hypot(*values)
    if not math.isfinite(length) or length == 0:
        raise ValueError("Invalid embedding magnitude")
    return [value / length for value in values]


def matches(probe, reference, dimension):
    threshold = match_threshold(dimension)
    try:
        a = unit_vector(probe, dimension)
        b = unit_vector(reference, dimension)
    except (TypeError, ValueError):
        return False
    return math.fsum(x * y for x, y in zip(a, b)) >= threshold


class FaceModel:
    def __init__(self, path, dimension):
        import cv2
        import numpy as np
        from tflite_runtime.interpreter import Interpreter

        self.cv2 = cv2
        self.np = np
        self.dimension = dimension
        self.lock = Lock()
        self.detector = cv2.CascadeClassifier(cv2.data.haarcascades + "haarcascade_frontalface_default.xml")
        if self.detector.empty():
            raise ValueError("Face detector failed to load")
        data = path.read_bytes()
        self.sha256 = hashlib.sha256(data).hexdigest()
        self.interpreter = Interpreter(model_content=data, num_threads=2)
        self.interpreter.allocate_tensors()
        input_info, = self.interpreter.get_input_details()
        output_info, = self.interpreter.get_output_details()
        batch, height, width, channels = input_info["shape"]
        if (batch != 1 or channels != 3 or not 32 <= height <= 256 or not 32 <= width <= 256
                or input_info["dtype"] != np.float32 or output_info["dtype"] != np.float32
                or tuple(output_info["shape"]) != (1, dimension)):
            raise ValueError("Model must take float32 NHWC RGB and return one float32 embedding")
        self.input_index = input_info["index"]
        self.output_index = output_info["index"]
        self.size = (int(width), int(height))

    def extract(self, photo):
        cv2, np = self.cv2, self.np
        rgb = np.asarray(photo)
        gray = cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY)
        with self.lock:
            boxes = self.detector.detectMultiScale(gray, scaleFactor=1.1, minNeighbors=5, minSize=(45, 45))
            if len(boxes) != 1:
                raise InvalidFace("Ảnh phải chứa đúng một khuôn mặt rõ nét.")
            x, y, width, height = boxes[0]
            image = cv2.resize(rgb[y:y + height, x:x + width], self.size, interpolation=cv2.INTER_NEAREST)
            tensor = (image.astype(np.float32) - 127.5) / 128.0
            try:
                self.interpreter.set_tensor(self.input_index, tensor[None, ...])
                self.interpreter.invoke()
                vector = self.interpreter.get_tensor(self.output_index)[0]
                embedding = unit_vector(vector, self.dimension)
            except (RuntimeError, ValueError) as exc:
                raise FaceUnavailable("Face model inference failed") from exc
        return embedding, photo.crop((x, y, x + width, y + height))


@lru_cache(maxsize=2)
def _load_model(path, dimension):
    return FaceModel(Path(path), dimension)


def get_model(dimension):
    fallback = str(LEGACY_MODEL) if dimension == 192 else ""
    path = os.getenv(f"FACE_MODEL_{dimension}_PATH", fallback)
    if not path:
        raise FaceUnavailable(f"Configure FACE_MODEL_{dimension}_PATH")
    match_threshold(dimension)
    try:
        return _load_model(path, dimension)
    except (OSError, ImportError, RuntimeError, ValueError) as exc:
        raise FaceUnavailable(f"Could not load the {dimension}-dimensional face model") from exc
