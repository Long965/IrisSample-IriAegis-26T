"""
Mô-đun suy luận Video Deepfake / AI Video Detection (6 kênh RGB + |I(t) - I(t-k)|):
  - Face Detector : blaze_face_short_range.tflite (MediaPipe BlazeFace 128x128)
  - Video AI Model: deepfake_6ch.onnx (MobileNetV3-Large 6ch, ONNX Runtime)
  - Cấu hình      : deploy_config.json (tự động nạp mean, std, frame_gap_k, threshold, window)

Quy trình xử lý chuỗi khung hình từ webcam Web:
  1. Dò khuôn mặt từng frame bằng BlazeFace (hoặc fallback bbox từ MediaPipe client),
     mở rộng khung theo `bbox_expand_ratio` (0.25) và resize về 224x224 RGB [0..1].
  2. Ghép cặp (t - k, t) với k = frame_gap_k (4), tạo tensor 6 kênh:
       [R(t), G(t), B(t), |R(t)-R(t-k)|, |G(t)-G(t-k)|, |B(t)-B(t-k)|]
     và chuẩn hóa bằng (mean_6ch, std_6ch).
  3. Chạy suy luận batch qua ONNX Runtime để lấy xác suất giả mạo `fake_prob` cho từng cặp,
     sau đó làm mượt theo cửa sổ `temporal_smoothing_window` (6 cặp gần nhất).
  4. So sánh với `threshold` (0.6479): fake_prob < threshold => người thật (is_real=True).
"""
import json
import logging
import os
import threading
import time
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional, Tuple

import cv2
import numpy as np

try:
    import onnxruntime as ort
except ImportError:  # pragma: no cover
    ort = None

try:
    from ai_edge_litert.interpreter import Interpreter
except ImportError:  # pragma: no cover
    try:
        from tflite_runtime.interpreter import Interpreter
    except ImportError:
        try:
            import tensorflow as tf # cho BlazeFace
            Interpreter = tf.lite.Interpreter
        except ImportError:
            Interpreter = None

logger = logging.getLogger("VideoDeepfakeModel")

# Duyệt comment của jsonc 
def _strip_json_comments(text: str) -> str:
    out = []
    i, n = 0, len(text)
    in_str = False
    while i < n:
        c = text[i]
        if in_str:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(text[i + 1])
                i += 2
                continue
            if c == '"':
                in_str = False
            i += 1
        elif c == '"':
            in_str = True
            out.append(c)
            i += 1
        elif text.startswith("//", i):
            while i < n and text[i] != "\n":
                i += 1
        elif text.startswith("/*", i):
            end = text.find("*/", i + 2)
            i = n if end == -1 else end + 2
        else:
            out.append(c)
            i += 1
    return "".join(out)

# Tìm file json - jsonc
def resolve_config_path(path: str) -> str:
    if os.path.exists(path):
        return path
    base, ext = os.path.splitext(path)
    alt = base + (".jsonc" if ext.lower() == ".json" else ".json")
    return alt if os.path.exists(alt) else path

# =====================================================================================
# 1. BlazeFace Short-Range TFLite Detector (128x128, 896 anchors)
# =====================================================================================

class BlazeFaceDetector:

    INPUT_SIZE = 128
    MIN_SCORE_THRESHOLD = 0.50
    NMS_IOU_THRESHOLD = 0.30

    def __init__(self, model_path: str):
        self._lock = threading.Lock() 
        self.tflite = None
        self.is_model_loaded = False
        self._input_index = 0
        self._reg_index = 0
        self._cls_index = 1
        self._anchors = self._generate_anchors() # tham chiếu điểm

        if Interpreter is None:
            logger.error("[ERROR]: Không tìm thấy TFLite/LiteRT Interpreter cho BlazeFace.")
            return
        if not os.path.exists(model_path):
            logger.warning("[WARNING]: Chưa tìm thấy file BlazeFace: %s", model_path)
            return
        # Nạp model TFLite ----
        try:
            try:
                self.tflite = Interpreter(model_path=model_path, num_threads=2)
            except TypeError:
                self.tflite = Interpreter(model_path=model_path)
            self.tflite.allocate_tensors()

            # lấy input của model
            in_det = self.tflite.get_input_details()[0]
            self._input_index = in_det["index"]

            # lấy output 
            out_dets = self.tflite.get_output_details()
            for d in out_dets:
                shape = [int(v) for v in d["shape"]]
                if len(shape) == 3 and shape[2] == 16:
                    self._reg_index = d["index"]
                elif len(shape) == 3 and shape[2] == 1:
                    self._cls_index = d["index"]

            self.is_model_loaded = True
            logger.info("[INFOR]: Đã nạp thành công BlazeFace TFLite (%s)", os.path.basename(model_path))
        except Exception as e:  # noqa: BLE001
            logger.error("[ERROR]: Lỗi nạp BlazeFace TFLite: %s", e)
            self.tflite = None
            self.is_model_loaded = False

    @staticmethod
    # BlazeFace AI
    def _generate_anchors() -> np.ndarray:
        # Sinh 896 anchor chuẩn của MediaPipe BlazeFace short-range [ 16x16x2 + 8x8x6 ]
        anchors = []
        for grid_size, num_anchors in ((16, 2), (8, 6)):
            for y in range(grid_size):
                for x in range(grid_size):
                    cx = (x + 0.5) / grid_size
                    cy = (y + 0.5) / grid_size
                    for _ in range(num_anchors):
                        anchors.append((cx, cy))
        return np.asarray(anchors, dtype=np.float32)

    def detect_face(
        self,
        img_bgr: Optional[np.ndarray],
        min_score: float = MIN_SCORE_THRESHOLD,
    ) -> Optional[Tuple[int, int, int, int]]:
        
        # Trả về bounding box (x1, y1, x2, y2) của khuôn mặt chính theo pixel gốc / None
        # Kiểm tra đầu vào :
        if not self.is_model_loaded or self.tflite is None or img_bgr is None or img_bgr.size == 0:
            return None

        # Xác định kích thước ảnh
        h, w = img_bgr.shape[:2]
        size = max(h, w)
        # Tính khoảng trống cần thêm
        pad_x = (size - w) // 2
        pad_y = (size - h) // 2

        # Ảnh --> hình vuông letter box
        square = np.zeros((size, size, 3), dtype=np.uint8)
        square[pad_y:pad_y + h, pad_x:pad_x + w] = img_bgr

        # Resize và chuẩn hóa
        resized = cv2.resize(square, (self.INPUT_SIZE, self.INPUT_SIZE), interpolation=cv2.INTER_LINEAR)
        rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB).astype(np.float32)

        # BGR --> RGB và dữ liệu sang số thực
        inp = ((rgb / 127.5) - 1.0)[np.newaxis, ...]
        inp = np.ascontiguousarray(inp, dtype=np.float32)

        # Đưa ảnh vào AI để nhận diện
        with self._lock:
            self.tflite.set_tensor(self._input_index, inp)
            self.tflite.invoke()
            regs = np.array(self.tflite.get_tensor(self._reg_index)[0], dtype=np.float32)
            clss = np.array(self.tflite.get_tensor(self._cls_index)[0, :, 0], dtype=np.float32)

        # Tính độ tin cậy
        scores = 1.0 / (1.0 + np.exp(-np.clip(clss, -80.0, 80.0)))
        mask = scores >= min_score
        if not np.any(mask):
            return None

        # Lấy dự đoán đạt yêu cầu 
        sel_scores = scores[mask]
        sel_regs = regs[mask]
        sel_anc = self._anchors[mask]

        # Tính tọa độ khuôn mặt 
        cx = sel_regs[:, 0] / self.INPUT_SIZE + sel_anc[:, 0] 
        cy = sel_regs[:, 1] / self.INPUT_SIZE + sel_anc[:, 1]
        bw = sel_regs[:, 2] / self.INPUT_SIZE
        bh = sel_regs[:, 3] / self.INPUT_SIZE

        # Tính 4 góc của hình chữ nhật bao quanh mặt
        x1 = cx - bw / 2.0
        y1 = cy - bh / 2.0
        x2 = cx + bw / 2.0
        y2 = cy + bh / 2.0

        # Non maximum suppression
        best = int(np.argmax(sel_scores))

        # Intersection over union 
        ix1 = np.maximum(x1[best], x1)
        iy1 = np.maximum(y1[best], y1)
        ix2 = np.minimum(x2[best], x2)
        iy2 = np.minimum(y2[best], y2)

        inter = np.maximum(0.0, ix2 - ix1) * np.maximum(0.0, iy2 - iy1)
        union = (bw[best] * bh[best]) + (bw * bh) - inter + 1e-6
        ov = (inter / union) >= self.NMS_IOU_THRESHOLD
        
        weights = sel_scores[ov]
        boxes = np.stack([x1[ov], y1[ov], x2[ov], y2[ov]], axis=1)
        w_box = np.sum(boxes * weights[:, None], axis=0) / np.sum(weights)

        # Chuyển tọa độ về ảnh gốc
        px1 = int(max(0, round(float(w_box[0]) * size - pad_x)))
        py1 = int(max(0, round(float(w_box[1]) * size - pad_y)))
        px2 = int(min(w, round(float(w_box[2]) * size - pad_x)))
        py2 = int(min(h, round(float(w_box[3]) * size - pad_y)))

        # Kiểm tra kích thước mặt
        if px2 - px1 < 10 or py2 - py1 < 10:
            return None
        return px1, py1, px2, py2

    @staticmethod
    def crop_face(
        img_bgr: np.ndarray,
        box: Tuple[int, int, int, int], #Tọa độ mặt từ detect_face()
        expand_ratio: float = 0.25,     # Tỉ lệ mở rộng vùng cắt 25%
    ) -> Optional[np.ndarray]:
        # Lấy kích thước - tọa độ mặt 
        h, w = img_bgr.shape[:2]
        x1, y1, x2, y2 = box
        bw = x2 - x1
        bh = y2 - y1
        if bw <= 0 or bh <= 0:
            return None

        # Khoảng mở rộng mặt
        pad_w = bw * expand_ratio
        pad_h = bh * expand_ratio

        # Tọa độ mới
        # Lấy vùng theo chiều dọc 
        ex1 = max(0, int(round(x1 - pad_w))) # cạnh trái
        ey1 = max(0, int(round(y1 - pad_h))) # cạnh trên

        # Lấy vùng theo chiều ngang
        ex2 = min(w, int(round(x2 + pad_w))) # cạnh phải
        ey2 = min(h, int(round(y2 + pad_h))) # cạnh dưới

        crop = img_bgr[ey1:ey2, ex1:ex2]
        return crop if crop.size > 0 else None


# =====================================================================================
# 2. VideoDeepfakeHelper (deepfake_6ch.onnx + deploy_config.json)
# =====================================================================================

@dataclass
class VideoDeepfakeResult:
    is_real: bool
    fake_prob: float 
    real_prob: float 
    threshold: float

    has_face: bool = True
    num_frames: int = 0 
    num_faces_detected: int = 0 
    num_pairs: int = 0
    frame_gap_used: int = 0 
    pair_probs: List[float] = field(default_factory=list) 
    inference_ms: float = 0.0
    error: Optional[str] = None

    def to_dict(self) -> Dict[str, Any]:
        return {
            "is_real": self.is_real,
            "is_fake": not self.is_real,
            "fake_prob": round(float(self.fake_prob), 4),
            "real_prob": round(float(self.real_prob), 4),
            "threshold": round(float(self.threshold), 4),
            "has_face": self.has_face,
            "num_frames": self.num_frames,
            "num_faces_detected": self.num_faces_detected,
            "num_pairs": self.num_pairs,
            "frame_gap_used": self.frame_gap_used,
            "pair_probs": [round(float(p), 4) for p in self.pair_probs],
            "inference_ms": round(float(self.inference_ms), 2),
            "error": self.error,
        }
    
#====================================================================
# Model nhận diện Video AI / Deepfake 6 kênh (MobileNetV3-Large ONNX)
#====================================================================

class VideoDeepfakeHelper:
    def __init__(self, onnx_path: str, blazeface_path: str, config_path: str):
        self.session = None
        self.is_model_loaded = False

        # Giá trị mặc định khớp deploy_config.json
        self.model_name = "mobilenetv3_large_100"
        self.input_name = "input_6ch"
        self.output_name = "fake_prob"
        self.input_height = 224
        self.input_width = 224
        self.frame_gap_k = 4    # tạo dữ liệu để AI so sánh sự thay đổi giữa 2 thời điểm
        self.bbox_expand_ratio = 0.25
        self.mean_6ch = np.array([0.485, 0.456, 0.406, 0.0, 0.0, 0.0], dtype=np.float32)
        self.std_6ch = np.array([0.229, 0.224, 0.225, 0.25, 0.25, 0.25], dtype=np.float32)
        self.threshold = 0.6479
        self.temporal_smoothing_window = 6

        self._load_config(config_path)
        self.face_detector = BlazeFaceDetector(blazeface_path)
        self._load_onnx(onnx_path)

    # Trả về trạng thái nạp model BlazeFace
    @property
    def is_blazeface_loaded(self) -> bool:
        return self.face_detector.is_model_loaded

    @property
    def recommended_frames(self) -> int:
        """Số frame lý tưởng để đủ cửa sổ làm mượt: k + window (4 + 6 = 10)."""
        return self.frame_gap_k + self.temporal_smoothing_window

    # Đọc File cấu hình 
    def _load_config(self, config_path: str) -> None:
        config_path = resolve_config_path(config_path)
        if not os.path.exists(config_path):
            logger.warning("[WARNING]: Không tìm thấy %s, dùng cấu hình mặc định.", config_path)
            return
        try:
            with open(config_path, "r", encoding="utf-8-sig") as f:
                cfg = json.loads(_strip_json_comments(f.read()))

            # Lấy thông số từ Dictionary
            self.model_name = str(cfg.get("model_name", self.model_name))
            self.input_name = str(cfg.get("input_name", self.input_name))
            self.output_name = str(cfg.get("output_name", self.output_name))
            
            # Đọc kích thước đầu vào model - tensor shape          
            input_shape = cfg.get("input_shape")
            if isinstance(input_shape, list) and len(input_shape) == 4:
                self.input_height = int(input_shape[2])
                self.input_width = int(input_shape[3])
            self.frame_gap_k = int(cfg.get("frame_gap_k", self.frame_gap_k))
            self.bbox_expand_ratio = float(cfg.get("bbox_expand_ratio", self.bbox_expand_ratio))
            
            # Đọc mean & std
            if "mean_6ch" in cfg and len(cfg["mean_6ch"]) == 6:
                self.mean_6ch = np.asarray(cfg["mean_6ch"], dtype=np.float32)
            if "std_6ch" in cfg and len(cfg["std_6ch"]) == 6:
                self.std_6ch = np.asarray(cfg["std_6ch"], dtype=np.float32)
            
            # Đọc threshold & window
            self.threshold = float(cfg.get("threshold", self.threshold))
            self.temporal_smoothing_window = int(
                cfg.get("temporal_smoothing_window", self.temporal_smoothing_window)
            )

            # Ghi log thông tin
            logger.info(
                "[INFOR]: Đã nạp %s: model=%s, size=%dx%d, k=%d, window=%d, threshold=%.4f",
                os.path.basename(config_path), self.model_name, self.input_width, self.input_height,
                self.frame_gap_k, self.temporal_smoothing_window, self.threshold,
            )

            # Xử lý lỗi 
        except Exception as e:  # noqa: BLE001
            logger.error("[ERROR]: Lỗi đọc %s: %s (dùng cấu hình mặc định)", os.path.basename(config_path), e)

    # Khởi tạo model ONNX
    def _load_onnx(self, onnx_path: str) -> None:
        if ort is None:
            logger.error("[ERROR]: Chưa cài đặt onnxruntime [pip install onnxruntime]")
            return
        if not os.path.exists(onnx_path):
            logger.warning("[WARNING]: Chưa tìm thấy file ONNX: %s", onnx_path)
            return
        try:
            self.session = ort.InferenceSession(onnx_path, providers=["CPUExecutionProvider"])
            self.input_name = self.session.get_inputs()[0].name
            self.output_name = self.session.get_outputs()[0].name
            self.is_model_loaded = True
            logger.info("[INFOR]: Mô hình Video Deepfake ONNX (%s) đã nạp thành công!", os.path.basename(onnx_path))
        except Exception as e:  # noqa: BLE001
            logger.error("[ERROR]: Lỗi nạp mô hình ONNX %s: %s", onnx_path, e)
            self.session = None
            self.is_model_loaded = False

    # Chuyển tọa độ khuôn mặt sang px
    def _bbox_norm_to_pixels(
        self,
        img_bgr: np.ndarray,
        norm_bbox: Tuple[float, float, float, float],
    ) -> Optional[Tuple[int, int, int, int]]:

        # Lấy kích thước ảnh 
        h, w = img_bgr.shape[:2]

        # Tách tọa độ 
        bx, by, bw, bh = norm_bbox

        # Chuyển sang pixel
        x1 = int(max(0, round(bx * w)))
        y1 = int(max(0, round(by * h)))
        x2 = int(min(w, round((bx + bw) * w)))
        y2 = int(min(h, round((by + bh) * h)))

        # Kiểm tra kích thước nhỏ hơn <10px = skip
        if x2 - x1 < 10 or y2 - y1 < 10:
            return None
        return x1, y1, x2, y2

    # Phân tích chuỗi video 
    def analyze_frames(self,frames_bgr: List[np.ndarray],fallback_bbox: Optional[Tuple[float, float, float, float]] = None,) -> VideoDeepfakeResult:

       # Thời gian & đếm số frame đầu vào
        t_start = time.perf_counter()
        n_frames = len(frames_bgr)

        # Kiếm tra trạng thái model onnx
        if not self.is_model_loaded or self.session is None:
            return VideoDeepfakeResult(
                is_real=False,
                fake_prob=1.0,
                real_prob=0.0,
                threshold=self.threshold,
                has_face=False,
                num_frames=n_frames,
                error="[ERROR]: Model Video Deepfake ONNX chưa được nạp.",
            )

        # Kiểm tra số lượng frame 
        if n_frames < 2:
            return VideoDeepfakeResult(
                is_real=False,
                fake_prob=1.0,
                real_prob=0.0,
                threshold=self.threshold,
                has_face=False,
                num_frames=n_frames,
                error="[ERROR]: Cần tối thiểu 2 khung hình để phân tích chuỗi video AI.",
            )

# ============================================================
# TÌM VÀ CẮT KHUÔN MẶT TRONG TỪNG FRAME 
# ============================================================
        
        rgb_crops: List[Optional[np.ndarray]] = [] # lưu ảnh mặt đã cắt của từng frame
        last_box: Optional[Tuple[int, int, int, int]] = None # lưu tọa độ khuôn mặt được tìm gần nhất
        blazeface_hits = 0 # đếm số BlazeFace phát hiện được khuôn mặt

        # Duyệt qua từng frame
        for img_bgr in frames_bgr:
            rgb_crops.append(None)

            # Kiểm tra Frame có hợp lệ (?)
            if img_bgr is None or img_bgr.size == 0:
                continue

            # BlazeFace tìm khuôn mặt
            box = self.face_detector.detect_face(img_bgr)
            if box is not None:
                last_box = box
                blazeface_hits += 1
            elif last_box is not None:
                box = last_box
            # Tọa độ khuôn mặt dự phòng do client provided
            elif fallback_bbox is not None:
                box = self._bbox_norm_to_pixels(img_bgr, fallback_bbox)

            if box is None:
                continue
            
            crop = BlazeFaceDetector.crop_face(img_bgr, box, expand_ratio=self.bbox_expand_ratio)
            if crop is None:
                continue

            # Đưa ảnh về kích thước chuẩn [244x244]
            resized = cv2.resize(crop, (self.input_width, self.input_height), interpolation=cv2.INTER_LINEAR)

            # bgr > rgb / dữ liệu > số thực / đưa giá trị px 0-255 > 0-1
            rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB).astype(np.float32) / 255.0
            rgb_crops[-1] = rgb

        # Kiểm tra số frame có khuôn mặt 
        valid_count = sum(1 for c in rgb_crops if c is not None)
        if valid_count < 2:
            return VideoDeepfakeResult(
                is_real=False,
                fake_prob=1.0,
                real_prob=0.0,
                threshold=self.threshold,
                has_face=False,
                num_frames=n_frames,
                num_faces_detected=blazeface_hits,
                inference_ms=(time.perf_counter() - t_start) * 1000.0,
                error="[ERROR]:Không phát hiện đủ khuôn mặt trong chuỗi khung hình!",
            )

        # Ghép các frame thành cặp
        gap = self.frame_gap_k if len(rgb_crops) > self.frame_gap_k else max(1, len(rgb_crops) - 1)

        # Tạo ds các cặp :(t-gap) vị trí frame trước / (t): hiện tại
        pair_indices = [
            (t - gap, t) for t in range(gap, len(rgb_crops))
            if rgb_crops[t] is not None and rgb_crops[t - gap] is not None
        ]

        # Giới hạn số cặp
        if not pair_indices:
            return VideoDeepfakeResult(
                is_real=False,
                fake_prob=1.0,
                real_prob=0.0,
                threshold=self.threshold,
                has_face=False,
                num_frames=n_frames,
                num_faces_detected=blazeface_hits,
                inference_ms=(time.perf_counter() - t_start) * 1000.0,
                error="[ERROR]: Không ghép được cặp khung hình hợp lệ (thiếu khuôn mặt ở nhiều frame)!",
            )
        if len(pair_indices) > self.temporal_smoothing_window:
            pair_indices = pair_indices[-self.temporal_smoothing_window:]

        # 3. Xây dựng batch 6 kênh: [R(t), G(t), B(t), |R(t)-R(t-k)|, |G(t)-G(t-k)|, |B(t)-B(t-k)|]
        batch_list = []

        # B1: Lấy 2 ảnh trong 1 cặp
        for idx_prev, idx_curr in pair_indices:
            curr = rgb_crops[idx_curr]
            prev = rgb_crops[idx_prev]

            # B2: Tính sự != biệt giữa 2 ảnh
            diff = np.abs(curr - prev)

            # B3: Ghép 2 dữ liệu lại
            feat = np.concatenate([curr, diff], axis=-1)  # (H, W, 6)

            # B4: Chuẩn hóa dl
            feat = (feat - self.mean_6ch) / self.std_6ch

            # B5: Đổi thứ tự chiều dl
            batch_list.append(np.transpose(feat, (2, 0, 1)))  # (6, H, W)

        # B6: Ghép các cặp thành batch
        batch_tensor = np.ascontiguousarray(np.stack(batch_list, axis=0), dtype=np.float32)
        
        try:

        # =============================
        # ĐƯA DỮ LIỆU VÀO MODEL ONNX
        # =============================
            raw_out = self.session.run([self.output_name], {self.input_name: batch_tensor})[0]
            probs = np.clip(np.asarray(raw_out, dtype=np.float32).reshape(-1), 0.0, 1.0)
        except Exception as e:  # noqa: BLE001
            logger.error("[ERROR]: Lỗi suy luận ONNX Video Deepfake: %s", e)
            return VideoDeepfakeResult(
                is_real=False,
                fake_prob=1.0,
                real_prob=0.0,
                threshold=self.threshold,
                has_face=True,
                num_frames=n_frames,
                num_faces_detected=blazeface_hits,
                inference_ms=(time.perf_counter() - t_start) * 1000.0,
                error=f"[ERROR]: Lỗi suy luận Video AI: {e}",
            )

        # 5. Temporal smoothing (trung bình cửa sổ) và quyết định theo threshold
        fake_prob = float(np.mean(probs))
        real_prob = float(1.0 - fake_prob)
        is_real = bool(fake_prob < self.threshold)
        elapsed_ms = (time.perf_counter() - t_start) * 1000.0

        logger.info(
            "[SUCCESS]: Kết quả Video Deepfake AI -> FakeProb: %.4f (Threshold: %.4f, Pairs: %d, Gap: %d, %.1fms) => isReal: %s",
            fake_prob, self.threshold, len(probs), gap, elapsed_ms, is_real,
        )

        return VideoDeepfakeResult(
            is_real=is_real,
            fake_prob=fake_prob,
            real_prob=real_prob,
            threshold=self.threshold,
            has_face=True,
            num_frames=n_frames,
            num_faces_detected=blazeface_hits,
            num_pairs=len(probs),
            frame_gap_used=gap,
            pair_probs=[float(p) for p in probs],
            inference_ms=elapsed_ms,
        )

