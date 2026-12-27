"""
Module suy luận mô hình phát hiện Deepfake Realtime 6 kênh (deepfake_6ch.onnx).
Kiến trúc: MobileNetV3-Large nhận đầu vào 6 kênh [R(t), G(t), B(t), |ΔR|, |ΔG|, |ΔB|].
"""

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


# =====================================================================================
# CỤM 1: CẤU TRÚC DỮ LIỆU KẾT QUẢ PHÁT HIỆN DEEPFAKE
# =====================================================================================

@dataclass
class DeepfakeResult:
    """Đóng gói kết quả suy luận Deepfake cho một chuỗi frame."""
    is_fake: bool             # True nếu fake_score >= threshold (kết luận Deepfake)
    is_suspicious: bool       # True nếu fake_score >= suspicious_threshold (mức nghi ngờ)
    fake_score: float         # Điểm tổng hợp cuối cùng sau hybrid_topk_mean [0..1]
    pair_scores: List[float]  # Xác suất giả mạo của từng cặp frame (t, t - pair_gap)
    threshold: float          # Ngưỡng quyết định is_fake

    def to_dict(self) -> dict:
        """Chuyển kết quả sang dict gọn (làm tròn 4 chữ số) để trả về JSON API."""
        return {
            "is_fake": self.is_fake,
            "is_suspicious": self.is_suspicious,
            "fake_score": round(float(self.fake_score), 4),
            "threshold": round(float(self.threshold), 4),
            "num_pairs": len(self.pair_scores),
            "pair_scores": [round(float(s), 4) for s in self.pair_scores],
        }


# =====================================================================================
# CỤM 2: BỘ SUY LUẬN DEEPFAKE 6 KÊNH (ONNX RUNTIME)
# =====================================================================================

class DeepfakeOnnxHelper:
    """Chạy model deepfake_6ch.onnx (MobileNetV3-Large 6 kênh RGB + |Frame(t) - Frame(t-k)|)."""

    # ---------------------------------------------------------------------------------
    # 2.1. Khởi tạo cấu hình & nạp phiên ONNX Runtime
    # ---------------------------------------------------------------------------------
    def __init__(self, model_path: str, config_path: str):
        self._lock = threading.Lock()  # Khóa luồng đảm bảo an toàn khi nhiều request gọi đồng thời
        self.session = None
        self.is_model_loaded = False

        # [Nhóm A] Giá trị mặc định khớp deploy_config.json (dùng khi không đọc được file config)
        self.input_name = "input_6ch"
        self.output_name = "fake_prob"
        self.input_size = 224
        self.bbox_expand_ratio = 0.25  # Mở rộng bbox 25% mỗi phía để giữ vùng viền ghép mặt
        # Chuẩn hóa 6 kênh: 3 kênh RGB theo ImageNet, 3 kênh Diff khuếch đại bằng std=0.25
        self.mean_6ch = np.array([0.485, 0.456, 0.406, 0.0, 0.0, 0.0], dtype=np.float32).reshape(6, 1, 1)
        self.std_6ch = np.array([0.229, 0.224, 0.225, 0.25, 0.25, 0.25], dtype=np.float32).reshape(6, 1, 1)
        self.threshold = 0.6353
        self.suspicious_threshold = 0.4574
        # Tham số gộp điểm hybrid_topk_mean: lấy top 40% cặp cao nhất, trọng số 60%
        self.topk_ratio = 0.4
        self.topk_weight = 0.6

        # [Nhóm B] Đọc ghi đè cấu hình từ file deploy_config.json (nếu tồn tại)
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

        # [Nhóm C] Kiểm tra môi trường onnxruntime/file model và khởi tạo InferenceSession (CPU)
        if ort is None:
            logger.error("Chưa cài thư viện onnxruntime! Chạy: pip install onnxruntime")
            return

        if not os.path.exists(model_path):
            logger.warning("Chưa tìm thấy file %s", model_path)
            return

        try:
            sess_opts = ort.SessionOptions()
            sess_opts.intra_op_num_threads = 2  # Giới hạn 2 luồng CPU để chạy song song ổn định với MiniVision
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

    # ---------------------------------------------------------------------------------
    # 2.2. Tiền xử lý ảnh: Cắt vùng mặt mở rộng & chuẩn hóa RGB [0..1]
    # ---------------------------------------------------------------------------------
    def _crop_and_preprocess(
            self,
            frame_bgr: np.ndarray,
            bbox: Optional[Tuple[float, float, float, float]] = None
    ) -> np.ndarray:
        """Crop khuôn mặt theo bbox_expand_ratio (0.25), resize 224x224, trả về RGB float32 [0..1]."""
        h, w, _ = frame_bgr.shape

        # Bước 1: Mở rộng bbox thêm 25% mỗi phía để giữ vùng viền cằm/tóc (nơi dễ lộ mask Deepfake)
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

        # Bước 2: Resize về 224x224, chuyển hệ màu BGR -> RGB và đưa dải pixel về [0..1]
        resized = cv2.resize(frame_bgr, (self.input_size, self.input_size), interpolation=cv2.INTER_LINEAR)
        rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB).astype(np.float32) / 255.0
        return rgb

    # ---------------------------------------------------------------------------------
    # 2.3. Tạo Tensor 6 kênh & suy luận xác suất giả mạo cho 1 cặp frame
    # ---------------------------------------------------------------------------------
    def _predict_pair(self, rgb_t: np.ndarray, rgb_prev: np.ndarray) -> float:
        """Ghép 3 kênh RGB hiện tại + 3 kênh sai khác chuyển động |Frame(t) - Frame(t-k)| rồi chạy ONNX."""
        # Bước 1: Tính sai khác tuyệt đối giữa 2 thời điểm và ghép thành ảnh 6 kênh [H, W, 6]
        diff = np.abs(rgb_t - rgb_prev)
        img_6ch = np.concatenate([rgb_t, diff], axis=2)  # [H, W, 6]

        # Bước 2: Đổi trục sang NCHW [1, 6, 224, 224] và chuẩn hóa theo mean_6ch / std_6ch
        tensor = np.transpose(img_6ch, (2, 0, 1))        # [6, H, W]
        tensor = (tensor - self.mean_6ch) / self.std_6ch
        tensor = np.ascontiguousarray(tensor[np.newaxis, ...], dtype=np.float32)  # [1, 6, 224, 224]

        # Bước 3: Chạy suy luận ONNX trong lock để đảm bảo thread-safe
        with self._lock:
            out = self.session.run([self.output_name], {self.input_name: tensor})[0]
        return float(np.squeeze(out))

    # ---------------------------------------------------------------------------------
    # 2.4. Đánh giá toàn bộ chuỗi frame & tổng hợp điểm hybrid_topk_mean
    # ---------------------------------------------------------------------------------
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
        # Bước 1: Bỏ qua nếu model chưa nạp hoặc không đủ frame tạo ít nhất 1 cặp
        if not self.is_model_loaded or self.session is None or len(frames_bgr) <= pair_gap:
            return DeepfakeResult(False, False, 0.0, [], self.threshold)

        try:
            # Bước 2: Tiền xử lý toàn bộ frame hợp lệ (crop mặt -> resize -> RGB [0..1])
            rgbs = [self._crop_and_preprocess(f, bbox) for f in frames_bgr if f is not None and f.size > 0]
            if len(rgbs) <= pair_gap:
                return DeepfakeResult(False, False, 0.0, [], self.threshold)

            # Bước 3: Chấm điểm từng cặp frame liên tiếp cách nhau pair_gap
            pair_scores = [
                self._predict_pair(rgbs[i], rgbs[i - pair_gap])
                for i in range(pair_gap, len(rgbs))
            ]

            # Bước 4: Gộp điểm hybrid_topk_mean (60% trung bình top 40% cặp cao nhất + 40% trung bình toàn chuỗi)
            mean_all = float(np.mean(pair_scores))
            k = max(1, int(math.ceil(len(pair_scores) * self.topk_ratio)))
            topk_mean = float(np.mean(sorted(pair_scores, reverse=True)[:k]))
            final_score = self.topk_weight * topk_mean + (1.0 - self.topk_weight) * mean_all

            # Bước 5: So sánh ngưỡng quyết định, ghi log và trả về DeepfakeResult
            is_fake = final_score >= self.threshold
            is_suspicious = final_score >= self.suspicious_threshold
            logger.info(
                "[Deepfake6ch] pairs=%d, final_score=%.4f (threshold=%.4f) => is_fake=%s",
                len(pair_scores), final_score, self.threshold, is_fake
            )
            return DeepfakeResult(is_fake, is_suspicious, final_score, pair_scores, self.threshold)
        except Exception as e:
            logger.error("Lỗi evaluate_sequence Deepfake ONNX: %s", e)
            return DeepfakeResult(False, False, 0.0, [], self.threshold)