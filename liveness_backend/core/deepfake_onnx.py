import json
import logging
import math
import os
import threading
from dataclasses import dataclass
from typing import List, Optional, Tuple

import cv2
import numpy as np

try:
    import onnxruntime as ort
except ImportError:
    ort = None

logger = logging.getLogger("DeepfakeONNX")


@dataclass
class DeepfakeResult:
    is_fake: bool
    is_suspicious: bool
    fake_score: float
    pair_scores: List[float]
    threshold: float
    model_loaded: bool = True

    def to_dict(self) -> dict:
        return {
            "is_fake": self.is_fake,
            "is_suspicious": self.is_suspicious,
            "fake_score": round(float(self.fake_score), 4),
            "threshold": round(float(self.threshold), 4),
            "num_pairs": len(self.pair_scores),
            "pair_scores": [round(float(s), 4) for s in self.pair_scores],
            "model_loaded": self.model_loaded,
        }


class DeepfakeOnnxHelper:
    """Chạy model deepfake_6ch.onnx (MobileNetV3-Large 6 kênh RGB + |Frame(t) - Frame(t-k)|)."""

    def __init__(self, model_path: str, config_path: str):
        self._lock = threading.Lock()
        self.session = None
        self.is_model_loaded = False

        # Giá trị mặc định khớp deploy_config.json
        self.input_name = "input_6ch"
        self.output_name = "fake_prob"
        self.input_size = 224
        self.bbox_expand_ratio = 0.25
        self.mean_6ch = np.array([0.485, 0.456, 0.406, 0.0, 0.0, 0.0], dtype=np.float32).reshape(6, 1, 1)
        self.std_6ch = np.array([0.229, 0.224, 0.225, 0.25, 0.25, 0.25], dtype=np.float32).reshape(6, 1, 1)
        self.threshold = 0.6353
        self.suspicious_threshold = 0.4574
        self.topk_ratio = 0.4
        self.topk_weight = 0.6

        if os.path.exists(config_path):
            try:
                with open(config_path, "r", encoding="utf-8") as f:
                    cfg = json.load(f)
                self.input_name = cfg.get("input_name", self.input_name)
                self.output_name = cfg.get("output_name", self.output_name)
                shape = cfg.get("input_shape", [1, 6, 224, 224])
                if len(shape) == 4:
                    self.input_size = int(shape[2])
                self.bbox_expand_ratio = float(cfg.get("bbox_expand_ratio", self.bbox_expand_ratio))
                if "mean_6ch" in cfg:
                    self.mean_6ch = np.array(cfg["mean_6ch"], dtype=np.float32).reshape(6, 1, 1)
                if "std_6ch" in cfg:
                    self.std_6ch = np.array(cfg["std_6ch"], dtype=np.float32).reshape(6, 1, 1)
                self.threshold = float(cfg.get("threshold", self.threshold))
                self.suspicious_threshold = float(cfg.get("suspicious_threshold", self.suspicious_threshold))
                agg = cfg.get("aggregation", {})
                self.topk_ratio = float(agg.get("topk_ratio", self.topk_ratio))
                self.topk_weight = float(agg.get("topk_weight", self.topk_weight))
            except Exception as e:
                logger.warning("Không đọc được %s, dùng cấu hình mặc định: %s", config_path, e)

        if ort is None:
            logger.error("Chưa cài thư viện onnxruntime! Chạy: pip install onnxruntime")
            return

        if not os.path.exists(model_path):
            logger.warning("Chưa tìm thấy file %s", model_path)
            return

        try:
            sess_opts = ort.SessionOptions()
            sess_opts.intra_op_num_threads = 2
            self.session = ort.InferenceSession(
                model_path,
                sess_options=sess_opts,
                providers=["CPUExecutionProvider"]
            )
            self.is_model_loaded = True
            logger.info(
                "Deepfake 6ch ONNX sẵn sàng! Input=%s (%dx%d), Threshold=%.4f",
                self.input_name, self.input_size, self.input_size, self.threshold
            )
        except Exception as e:
            logger.error("Lỗi nạp Deepfake ONNX: %s", e)
            self.is_model_loaded = False

    def _crop_and_preprocess(
            self,
            frame_bgr: np.ndarray,
            bbox: Optional[Tuple[float, float, float, float]] = None
    ) -> np.ndarray:
        """Crop khuôn mặt theo bbox_expand_ratio (0.25), resize 224x224, trả về RGB float32 [0..1]."""
        h, w, _ = frame_bgr.shape
        if bbox is not None:
            bx, by, bw, bh = bbox
            pad_x = bw * self.bbox_expand_ratio
            pad_y = bh * self.bbox_expand_ratio
            x1 = int(max(0, (bx - pad_x) * w))
            y1 = int(max(0, (by - pad_y) * h))
            x2 = int(min(w, (bx + bw + pad_x) * w))
            y2 = int(min(h, (by + bh + pad_y) * h))
            if x2 - x1 >= 16 and y2 - y1 >= 16:
                frame_bgr = frame_bgr[y1:y2, x1:x2]

        resized = cv2.resize(frame_bgr, (self.input_size, self.input_size), interpolation=cv2.INTER_LINEAR)
        rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB).astype(np.float32) / 255.0
        return rgb

    def _predict_pair(self, rgb_t: np.ndarray, rgb_prev: np.ndarray) -> float:
        diff = np.abs(rgb_t - rgb_prev)
        img_6ch = np.concatenate([rgb_t, diff], axis=2)  # [H, W, 6]
        tensor = np.transpose(img_6ch, (2, 0, 1))        # [6, H, W]
        tensor = (tensor - self.mean_6ch) / self.std_6ch
        tensor = np.ascontiguousarray(tensor[np.newaxis, ...], dtype=np.float32)  # [1, 6, 224, 224]

        with self._lock:
            out = self.session.run([self.output_name], {self.input_name: tensor})[0]
        return float(np.squeeze(out))

    def evaluate_sequence(
            self,
            frames_bgr: List[np.ndarray],
            bbox: Optional[Tuple[float, float, float, float]] = None,
            pair_gap: int = 1
    ) -> DeepfakeResult:
        """
        Đánh giá chuỗi frame (lấy mẫu ~150ms/frame trên Web nên pair_gap=1 tương đương frame_gap_k=4 ở 30 FPS).
        Tổng hợp điểm bằng hybrid_topk_mean.
        """
        if not self.is_model_loaded or self.session is None:
            return DeepfakeResult(False, False, 0.0, [], self.threshold, model_loaded=False)

        if len(frames_bgr) <= pair_gap:
            return DeepfakeResult(False, False, 0.0, [], self.threshold, model_loaded=True)

        try:
            rgbs = [self._crop_and_preprocess(f, bbox) for f in frames_bgr if f is not None and f.size > 0]
            if len(rgbs) <= pair_gap:
                return DeepfakeResult(False, False, 0.0, [], self.threshold, model_loaded=True)

            pair_scores = [
                self._predict_pair(rgbs[i], rgbs[i - pair_gap])
                for i in range(pair_gap, len(rgbs))
            ]

            mean_all = float(np.mean(pair_scores))
            k = max(1, int(math.ceil(len(pair_scores) * self.topk_ratio)))
            topk_mean = float(np.mean(sorted(pair_scores, reverse=True)[:k]))
            final_score = self.topk_weight * topk_mean + (1.0 - self.topk_weight) * mean_all

            is_fake = final_score >= self.threshold
            is_suspicious = final_score >= self.suspicious_threshold
            logger.info(
                "[Deepfake6ch] pairs=%d, final_score=%.4f (threshold=%.4f) => is_fake=%s",
                len(pair_scores), final_score, self.threshold, is_fake
            )
            return DeepfakeResult(is_fake, is_suspicious, final_score, pair_scores, self.threshold, model_loaded=True)
        except Exception as e:
            logger.error("Lỗi evaluate_sequence Deepfake ONNX: %s", e)
            return DeepfakeResult(False, False, 0.0, [], self.threshold, model_loaded=self.is_model_loaded)
