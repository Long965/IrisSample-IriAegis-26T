import os
import time
import uuid
import math
import random
import sqlite3
import logging
import asyncio
from datetime import datetime
from typing import Tuple, Optional, List, Dict, Any
import cv2
import numpy as np

from fastapi import FastAPI, Request, Response, File, UploadFile, Form
from fastapi.responses import HTMLResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from fastapi.templating import Jinja2Templates
from fastapi.middleware.cors import CORSMiddleware
from core.tflite_models import AntiSpoofHelper, FaceMatchHelper, SpoofObjectDetectorHelper
from core.deepfake_onnx import DeepfakeOnnxHelper

# Cấu hình Logging
logging.basicConfig(level=logging.INFO, format="%(asctime)s - %(levelname)s - %(message)s")
logger = logging.getLogger("LivenessBackend")

# Đường dẫn tuyệt đối chuẩn (Đồng bộ với DatabaseHelper.java -> attendance.db)
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
DB_FILE = os.path.join(BASE_DIR, "attendance.db")
MODEL_PATH = os.path.join(BASE_DIR, "models", "minivision_anti_spoof.tflite")
FACE_MATCH_MODEL_PATH = os.path.join(BASE_DIR, "models", "mobile_face_net.tflite")
OBJECT_DETECTOR_MODEL_PATH = os.path.join(BASE_DIR, "models", "efficientdet_lite0.tflite")
DEEPFAKE_MODEL_PATH = os.path.join(BASE_DIR, "models", "deepfake_6ch.onnx")
DEEPFAKE_CONFIG_PATH = os.path.join(BASE_DIR, "models", "deploy_config.json")
UPLOAD_DIR = os.path.join(BASE_DIR, "uploads")

os.makedirs(os.path.join(UPLOAD_DIR, "students"), exist_ok=True)
os.makedirs(os.path.join(UPLOAD_DIR, "admins"), exist_ok=True)
os.makedirs(os.path.join(BASE_DIR, "models"), exist_ok=True)

app = FastAPI(
    title="Web Liveness Detection & Face Recognition API (1:1 Android Port)",
    description="Backend FastAPI đồng bộ 1:1 với AntiSpoofHelper, FaceMatchHelper, LivenessLogic, FaceCaptureActivity, AddStudentActivity, AdminDetailActivity và DatabaseHelper.",
    version="5.3.0"
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

app.mount("/static", StaticFiles(directory=os.path.join(BASE_DIR, "static")), name="static")
app.mount("/uploads", StaticFiles(directory=UPLOAD_DIR), name="uploads")
templates = Jinja2Templates(directory=os.path.join(BASE_DIR, "templates"))

# Nạp các mô hình AI & bộ phát hiện khuôn mặt cho ảnh upload tĩnh
anti_spoof_helper = AntiSpoofHelper(MODEL_PATH)
face_match_helper = FaceMatchHelper(FACE_MATCH_MODEL_PATH)
spoof_object_detector = SpoofObjectDetectorHelper(OBJECT_DETECTOR_MODEL_PATH)
deepfake_detector = DeepfakeOnnxHelper(DEEPFAKE_MODEL_PATH, DEEPFAKE_CONFIG_PATH)
haar_face_cascade = cv2.CascadeClassifier(cv2.data.haarcascades + "haarcascade_frontalface_default.xml")

# Lưu phiên Challenge Token dùng 1 lần (Lớp 3: Chống Postman / Replay Attack)
ACTIVE_CHALLENGES: Dict[str, Dict[str, Any]] = {}
CHALLENGE_TTL_SECONDS = 65  # Khớp timeout 45s + thời gian nháy Flash khi test

# Bộ 12 màu Flash và bảng xung đột màu gần giống nhau (tránh chọn cùng lượt)
FLASH_COLORS_12: List[Dict[str, Any]] = [
    {"id": "red",     "name": "Đỏ",          "hex": "#FF0000", "rgb": [255, 0, 0]},
    {"id": "orange",  "name": "Cam",         "hex": "#FF6A00", "rgb": [255, 106, 0]},
    {"id": "yellow",  "name": "Vàng",        "hex": "#FFD500", "rgb": [255, 213, 0]},
    {"id": "lime",    "name": "Xanh chanh",  "hex": "#66FF00", "rgb": [102, 255, 0]},
    {"id": "green",   "name": "Xanh lá",     "hex": "#00E640", "rgb": [0, 230, 64]},
    {"id": "teal",    "name": "Xanh ngọc",   "hex": "#00C896", "rgb": [0, 200, 150]},
    {"id": "cyan",    "name": "Lục lam",     "hex": "#00E5FF", "rgb": [0, 229, 255]},
    {"id": "sky",     "name": "Xanh da trời","hex": "#0088FF", "rgb": [0, 136, 255]},
    {"id": "blue",    "name": "Xanh dương",  "hex": "#0000FF", "rgb": [0, 0, 255]},
    {"id": "indigo",  "name": "Chàm",        "hex": "#6A00FF", "rgb": [106, 0, 255]},
    {"id": "purple",  "name": "Tím",         "hex": "#B400FF", "rgb": [180, 0, 255]},
    {"id": "magenta", "name": "Hồng cánh sen","hex": "#FF00AA", "rgb": [255, 0, 170]},
]

FLASH_COLOR_CONFLICTS: Dict[str, set] = {
    "red":     {"red", "orange", "magenta"},
    "orange":  {"orange", "red", "yellow"},
    "yellow":  {"yellow", "orange", "lime"},
    "lime":    {"lime", "yellow", "green"},
    "green":   {"green", "lime", "teal"},
    "teal":    {"teal", "green", "cyan"},
    "cyan":    {"cyan", "teal", "sky"},
    "sky":     {"sky", "cyan", "blue"},
    "blue":    {"blue", "sky", "indigo"},
    "indigo":  {"indigo", "blue", "purple"},
    "purple":  {"purple", "indigo", "magenta"},
    "magenta": {"magenta", "purple", "red"},
}


def select_random_flash_colors(count: Optional[int] = None) -> List[Dict[str, Any]]:
    """Chọn ngẫu nhiên 3-4 màu từ bộ 12 màu, đảm bảo không chọn 2 màu gần giống nhau."""
    target_count = count if count in (3, 4) else random.choice([3, 4])
    pool = list(FLASH_COLORS_12)
    random.shuffle(pool)
    chosen: List[Dict[str, Any]] = []
    blocked: set = set()
    for color in pool:
        if color["id"] in blocked:
            continue
        chosen.append(color)
        blocked |= FLASH_COLOR_CONFLICTS.get(color["id"], {color["id"]})
        if len(chosen) == target_count:
            return chosen
    # Fallback an toàn nếu shuffle rơi vào nhánh hẹp
    return [FLASH_COLORS_12[0], FLASH_COLORS_12[4], FLASH_COLORS_12[8]][:target_count]


# ==================== CƠ SỞ DỮ LIỆU SQLITE (attendance.db) ====================

def get_db_connection() -> sqlite3.Connection:
    conn = sqlite3.connect(DB_FILE)
    conn.row_factory = sqlite3.Row
    return conn


def init_db():
    conn = get_db_connection()
    cursor = conn.cursor()

    # Bảng students (khớp DatabaseHelper.java)
    cursor.execute("""
        CREATE TABLE IF NOT EXISTS students (
            student_id TEXT PRIMARY KEY,
            full_name TEXT,
            email TEXT,
            phone TEXT,
            photo_path TEXT,
            checkin_password TEXT
        )
    """)

    # Bảng admin (khớp DatabaseHelper.java: cột photo_path và role)
    cursor.execute("""
        CREATE TABLE IF NOT EXISTS admin (
            admin_id TEXT PRIMARY KEY,
            email TEXT UNIQUE NOT NULL,
            password TEXT NOT NULL,
            full_name TEXT NOT NULL,
            date_of_birth TEXT,
            phone TEXT,
            gender TEXT,
            photo_path TEXT,
            description TEXT,
            role TEXT NOT NULL DEFAULT 'ADMIN',
            admin_code TEXT
        )
    """)

    # Bảng checkin_history (khớp DatabaseHelper.java)
    cursor.execute("""
        CREATE TABLE IF NOT EXISTS checkin_history (
            checkin_id INTEGER PRIMARY KEY AUTOINCREMENT,
            student_id TEXT,
            subject_id TEXT,
            checkin_time TEXT,
            checkin_date TEXT
        )
    """)

    # Bảng liveness_logs (lưu chi tiết điểm AI & lý do để hiển thị trên Web test/Web chính)
    cursor.execute("""
        CREATE TABLE IF NOT EXISTS liveness_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            entity_id TEXT,
            folder TEXT,
            full_name TEXT,
            liveness_status TEXT,
            real_score REAL DEFAULT 0.0,
            shift_score REAL DEFAULT 0.0,
            match_similarity REAL DEFAULT 0.0,
            reason TEXT,
            timestamp TEXT
        )
    """)

    conn.commit()
    conn.close()


init_db()


def save_liveness_log(
        entity_id: str,
        folder: str,
        full_name: str,
        status: str,
        reason: str,
        real_score: float = 0.0,
        shift_score: float = 0.0,
        match_similarity: float = 0.0,
        subject_id: Optional[str] = None
):
    now = datetime.now()
    ts = now.strftime("%Y-%m-%d %H:%M:%S")
    conn = get_db_connection()
    conn.execute(
        """
        INSERT INTO liveness_logs (entity_id, folder, full_name, liveness_status, real_score, shift_score, match_similarity, reason, timestamp)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (entity_id, folder, full_name, status, real_score, shift_score, match_similarity, reason, ts)
    )
    # Nếu là sinh viên điểm danh PASSED -> ghi thêm vào checkin_history (chuẩn ngày YYYY-MM-DD đồng bộ Nhóm 1)
    if status == "PASSED" and folder == "students":
        conn.execute(
            """
            INSERT INTO checkin_history (student_id, subject_id, checkin_time, checkin_date)
            VALUES (?, ?, ?, ?)
            """,
            (entity_id, subject_id or "WEB_CHECKIN", now.strftime("%H:%M:%S"), now.strftime("%Y-%m-%d"))
        )
    conn.commit()
    conn.close()


def resolve_local_photo_path(entity_id: str, folder: str, db_photo_path: Optional[str]) -> Optional[str]:
    candidates = [
        os.path.join(UPLOAD_DIR, folder, f"avatar_{entity_id}.jpg"),
        os.path.join(UPLOAD_DIR, folder, f"face_{entity_id}.jpg"),
    ]
    if db_photo_path:
        if os.path.exists(db_photo_path) and os.path.isfile(db_photo_path):
            return db_photo_path
        base_name = os.path.basename(db_photo_path)
        if base_name:
            candidates.append(os.path.join(UPLOAD_DIR, folder, base_name))

    for path in candidates:
        if os.path.exists(path) and os.path.isfile(path):
            return path
    return None


def get_admin_role(admin_id: str) -> Optional[str]:
    conn = get_db_connection()
    row = conn.execute("SELECT role FROM admin WHERE admin_id = ?", (admin_id,)).fetchone()
    conn.close()
    return row["role"] if row else None


def fetch_all_users() -> List[Dict[str, Any]]:
    conn = get_db_connection()
    cursor = conn.cursor()
    users: List[Dict[str, Any]] = []

    cursor.execute("SELECT name FROM sqlite_master WHERE type='table'")
    tables = [r["name"] for r in cursor.fetchall()]

    if "students" in tables:
        for r in cursor.execute("SELECT * FROM students").fetchall():
            d = dict(r)
            eid = str(d.get("student_id") or "")
            if eid:
                ppath = d.get("photo_path") or ""
                local_photo = resolve_local_photo_path(eid, "students", ppath)
                users.append({
                    "entity_id": eid,
                    "folder": "students",
                    "full_name": d.get("full_name") or eid,
                    "role": "STUDENT",
                    "has_photo": local_photo is not None,
                    "local_photo": local_photo
                })

    if "admin" in tables:
        for r in cursor.execute("SELECT * FROM admin").fetchall():
            d = dict(r)
            eid = str(d.get("admin_id") or "")
            if eid:
                ppath = d.get("photo_path") or d.get("photo") or ""
                local_photo = resolve_local_photo_path(eid, "admins", ppath)
                users.append({
                    "entity_id": eid,
                    "folder": "admins",
                    "full_name": d.get("full_name") or eid,
                    "role": d.get("role") or "ADMIN",
                    "has_photo": local_photo is not None,
                    "local_photo": local_photo
                })

    conn.close()
    return users


# ==================== XỬ LÝ ẢNH & CROP ====================

def decode_image(file_bytes: bytes) -> np.ndarray:
    img = cv2.imdecode(np.frombuffer(file_bytes, np.uint8), cv2.IMREAD_COLOR)
    if img is None:
        raise ValueError("File tải lên không phải định dạng ảnh hợp lệ")
    return img


def detect_and_crop_face_static(img_bgr: np.ndarray, margin: float = 0.35) -> Optional[np.ndarray]:
    """Tương đương ML Kit FaceDetector ở AddStudentActivity & AdminDetailActivity."""
    if img_bgr is None or img_bgr.size == 0:
        return None
    gray = cv2.cvtColor(img_bgr, cv2.COLOR_BGR2GRAY)
    faces = haar_face_cascade.detectMultiScale(gray, scaleFactor=1.1, minNeighbors=5, minSize=(60, 60))
    if len(faces) == 0:
        return None
    x, y, w, h = max(faces, key=lambda f: f[2] * f[3])
    img_h, img_w, _ = img_bgr.shape

    pad_w = int(w * margin)
    pad_h = int(h * (margin + 0.05))

    x1 = max(0, x - pad_w)
    y1 = max(0, y - pad_h)
    x2 = min(img_w, x + w + pad_w)
    y2 = min(img_h, y + h + pad_h)

    cropped = img_bgr[y1:y2, x1:x2]
    return cropped if cropped.size > 0 else img_bgr


def get_face_crop_for_matching(img_bgr: np.ndarray, bx: Optional[float] = None, by: Optional[float] = None, bw: Optional[float] = None, bh: Optional[float] = None) -> np.ndarray:
    """Thống nhất 1 hàm cắt ảnh chuẩn (margin=0.20) cho cả Đăng ký, Upload, Check-duplicate và Xác thực."""
    if img_bgr is None or img_bgr.size == 0:
        return img_bgr
    cropped_haar = detect_and_crop_face_static(img_bgr, margin=0.20)
    if cropped_haar is not None and cropped_haar.size > 0:
        return cropped_haar
    if all(v is not None for v in (bx, by, bw, bh)):
        return crop_tight_face_1_0x(img_bgr, bx, by, bw, bh)
    return img_bgr


def check_face_lighting(face_bgr: np.ndarray, min_brightness: float = 65.0, max_brightness: float = 225.0) -> Tuple[bool, str]:
    """Kiểm tra độ sáng trung bình trên vùng khuôn mặt (kênh Y trong không gian YCrCb)."""
    ycrcb = cv2.cvtColor(face_bgr, cv2.COLOR_BGR2YCrCb)
    mean_luma = float(np.mean(ycrcb[:, :, 0]))
    if mean_luma < min_brightness:
        return False, f" Ánh sáng quá yếu ({mean_luma:.0f}/255)! Vui lòng bật đèn hoặc đến nơi đủ sáng rồi thử lại."
    if mean_luma > max_brightness:
        return False, f"Ánh sáng quá chói ({mean_luma:.0f}/255)! Vui lòng tránh ngược sáng hoặc giảm độ chói."
    return True, "OK"


def normalize_face_lighting(face_bgr: np.ndarray) -> np.ndarray:
    """Cân bằng ánh sáng cục bộ bằng CLAHE trên kênh L (LAB) để MobileFaceNet ổn định hơn khi đổi ánh sáng."""
    if face_bgr is None or face_bgr.size == 0:
        return face_bgr
    lab = cv2.cvtColor(face_bgr, cv2.COLOR_BGR2LAB)
    l_ch, a_ch, b_ch = cv2.split(lab)
    clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))
    l_norm = clahe.apply(l_ch)
    merged = cv2.merge((l_norm, a_ch, b_ch))
    return cv2.cvtColor(merged, cv2.COLOR_LAB2BGR)


def crop_tight_face_1_0x(img_bgr: np.ndarray, bx: float, by: float, bw: float, bh: float) -> np.ndarray:
    h, w, _ = img_bgr.shape
    x1, y1 = int(max(0, bx * w)), int(max(0, by * h))
    x2, y2 = int(min(w, (bx + bw) * w)), int(min(h, (by + bh) * h))
    if x2 - x1 < 10 or y2 - y1 < 10:
        return img_bgr
    cropped = img_bgr[y1:y2, x1:x2]
    return cropped if cropped.size > 0 else img_bgr


def crop_expanded_face_2_7x(img_bgr: np.ndarray, bx: float, by: float, bw: float, bh: float) -> np.ndarray:
    h, w, _ = img_bgr.shape
    cx, cy = (bx + bw / 2.0) * w, (by + bh / 2.0) * h
    max_dim = max(bw * w, bh * h) * 2.7 / 2.0
    x1, y1 = int(max(0, cx - max_dim)), int(max(0, cy - max_dim))
    x2, y2 = int(min(w, cx + max_dim)), int(min(h, cy + max_dim))
    cropped = img_bgr[y1:y2, x1:x2]
    return cropped if cropped.size > 0 else img_bgr


def is_valid_normalized_bbox(bx: float, by: float, bw: float, bh: float) -> bool:
    """Kiểm tra tọa độ bbox chuẩn hóa [0..1] hợp lệ (cho phép sai số biên nhẹ từ MediaPipe)."""
    if not all(math.isfinite(v) for v in (bx, by, bw, bh)):
        return False
    if bw <= 0.0 or bh <= 0.0 or bw > 1.5 or bh > 1.5:
        return False
    if bx < -0.5 or by < -0.5 or bx >= 1.0 or by >= 1.0:
        return False
    if (bx + bw) <= 0.0 or (by + bh) <= 0.0:
        return False
    return True


def extract_face_core_rgb(img_bgr: np.ndarray, bx: float, by: float, bw: float, bh: float) -> Tuple[float, float, float]:
    h, w, _ = img_bgr.shape
    x1 = int(max(0, (bx + 0.22 * bw) * w))
    y1 = int(max(0, (by + 0.22 * bh) * h))
    x2 = int(min(w, (bx + 0.78 * bw) * w))
    y2 = int(min(h, (by + 0.78 * bh) * h))
    if x2 - x1 < 8 or y2 - y1 < 8:
        x1, y1, x2, y2 = int(w * 0.35), int(h * 0.35), int(w * 0.65), int(h * 0.65)
    core = img_bgr[y1:y2, x1:x2]
    mean_bgr = np.mean(core, axis=(0, 1))
    return float(mean_bgr[2]), float(mean_bgr[1]), float(mean_bgr[0])


def extract_background_rgb(img_bgr: np.ndarray, bx: float, by: float, bw: float, bh: float) -> Tuple[float, float, float]:
    """Lấy giá trị RGB trung bình của vùng phông nền xung quanh khuôn mặt."""
    h, w, _ = img_bgr.shape
    mask = np.ones((h, w), dtype=bool)
    pad_x, pad_y = bw * 0.12, bh * 0.12
    x1 = int(max(0, (bx - pad_x) * w))
    y1 = int(max(0, (by - pad_y) * h))
    x2 = int(min(w, (bx + bw + pad_x) * w))
    y2 = int(min(h, (by + bh + pad_y) * h))
    mask[y1:y2, x1:x2] = False
    bg_pixels = img_bgr[mask]
    if bg_pixels.size == 0:
        # Fallback về 4 góc ảnh nếu mặt chiếm toàn khung
        corners = np.concatenate([
            img_bgr[:max(4, h // 10), :max(4, w // 10)].reshape(-1, 3),
            img_bgr[:max(4, h // 10), -max(4, w // 10):].reshape(-1, 3),
        ], axis=0)
        mean_bgr = np.mean(corners, axis=0)
    else:
        mean_bgr = np.mean(bg_pixels, axis=0)
    return float(mean_bgr[2]), float(mean_bgr[1]), float(mean_bgr[0])


def _centered_unit_rgb(rgb: Tuple[float, float, float]) -> np.ndarray:
    vec = np.array(rgb, dtype=np.float32)
    centered = vec - float(np.mean(vec))
    norm = float(np.linalg.norm(centered))
    return centered / norm if norm > 1e-6 else np.zeros(3, dtype=np.float32)


def evaluate_multicolor_flash_cycle(
        rgb_base_face: Tuple[float, float, float],
        rgb_base_bg: Tuple[float, float, float],
        flash_samples: List[Tuple[Dict[str, Any], Tuple[float, float, float], Tuple[float, float, float]]]
) -> Tuple[bool, float, str]:
    """
    Đối chiếu biến thiên màu vùng mặt vs phông nền theo chuỗi 3-4 màu ngẫu nhiên từ bộ 12 màu.
    flash_samples: danh sách [(color_cfg, rgb_face, rgb_bg), ...]
    """
    if not flash_samples:
        return False, 0.0, "Thiếu dữ liệu khung hình Flash!"

    # Kiểm tra độ chói quá cao trên toàn bộ các frame Flash
    lumas = [0.299 * f[0] + 0.587 * f[1] + 0.114 * f[2] for _, f, _ in flash_samples]
    if all(l > 240.0 for l in lumas):
        return False, 0.0, "Phát hiện độ chói đèn nền màn hình quá cao"

    base_face = np.array(rgb_base_face, dtype=np.float32)
    base_bg = np.array(rgb_base_bg, dtype=np.float32)

    aligned_count = 0
    global_spoof_count = 0
    face_projections: List[float] = []

    for color_cfg, rgb_face, rgb_bg in flash_samples:
        target_dir = _centered_unit_rgb(tuple(color_cfg["rgb"]))
        face_delta = np.array(rgb_face, dtype=np.float32) - base_face
        bg_delta = np.array(rgb_bg, dtype=np.float32) - base_bg

        # Độ dịch chuyển màu mặt theo đúng hướng màu Flash kỳ vọng
        face_proj = float(np.dot(face_delta, target_dir))
        bg_proj = float(np.dot(bg_delta, target_dir))
        face_projections.append(face_proj)

        # Phông nền đổi màu mạnh hơn mặt theo cùng hướng -> nghi ngờ filter/ánh sáng môi trường đồng loạt
        if bg_proj > 3.0 and bg_proj > max(face_proj, 0.0) * 1.6:
            global_spoof_count += 1

        # Mặt phản xạ đúng hướng màu Flash và không bị nền lấn át
        if face_proj >= 0.30 and (face_proj - bg_proj) >= -1.5:
            aligned_count += 1

    avg_shift = float(np.mean(face_projections)) if face_projections else 0.0
    required_pass = max(2, len(flash_samples) - 1)

    if global_spoof_count >= required_pass:
        return False, round(avg_shift, 4), "Phát hiện biến thiên phông nền bất thường! (Nghi ngờ giả lập ánh sáng)"

    passed = (aligned_count >= required_pass) and (avg_shift >= 0.35)
    if not passed:
        return False, round(avg_shift, 4), (
            f"Phát hiện video giả mạo! (Phản xạ Flash {aligned_count}/{len(flash_samples)} màu không đạt)"
        )
    return True, round(avg_shift, 4), "Hợp lệ"


# ==================== CHECK TRÙNG & CHÍNH CHỦ ====================

def check_if_face_already_exists(
        new_face_bgr: np.ndarray,
        current_entity_id: str,
        folder: str
) -> Optional[Any]:
    if not face_match_helper.is_model_loaded or new_face_bgr is None or new_face_bgr.size == 0:
        return None

    new_emb = face_match_helper.get_face_embedding(normalize_face_lighting(new_face_bgr))
    if new_emb is None:
        return None

    dir_path = os.path.join(UPLOAD_DIR, folder)
    if not os.path.exists(dir_path):
        return None

    # AdminDetailActivity: chỉ so trùng trong CÙNG role (SUPER_ADMIN vs SUPER_ADMIN, ADMIN vs ADMIN)
    my_role = get_admin_role(current_entity_id) if folder == "admins" else None

    for filename in os.listdir(dir_path):
        if not filename.lower().endswith(".jpg") or filename.startswith("temp_"):
            continue
        if filename in (f"avatar_{current_entity_id}.jpg", f"face_{current_entity_id}.jpg"):
            continue

        other_id = filename.replace("avatar_", "").replace("face_", "").replace(".jpg", "")
        if folder == "admins" and my_role is not None:
            other_role = get_admin_role(other_id)
            if other_role is not None and my_role != other_role:
                continue

        file_full_path = os.path.join(dir_path, filename)
        try:
            ref_img = cv2.imread(file_full_path)
            if ref_img is None or ref_img.size == 0:
                continue
            exist_emb = face_match_helper.get_face_embedding(normalize_face_lighting(ref_img))
            if exist_emb is not None:
                matched, similarity = face_match_helper.compare_faces(exist_emb, new_emb)
                if matched and similarity is not None:
                    return other_id, float(similarity)
        except Exception as e:
            logger.error(f"Lỗi đọc file đối chiếu {filename}: {e}")

    return None


def validate_and_save_photo(
        full_img_bgr: np.ndarray,
        entity_id: str,
        folder: str,
        bx: float = 0.25, by: float = 0.20, bw: float = 0.50, bh: float = 0.60
) -> Tuple[bool, str, Dict[str, Any]]:
    save_folder = folder if folder in ("students", "admins") else "students"
    users = fetch_all_users()
    target_user = next((u for u in users if u["entity_id"] == entity_id and u["folder"] == save_folder), None)
    full_name = target_user["full_name"] if target_user else entity_id

    face_crop = get_face_crop_for_matching(full_img_bgr, bx, by, bw, bh)

    light_ok, light_msg = check_face_lighting(face_crop)
    if not light_ok:
        return False, light_msg, {}

    new_emb = face_match_helper.get_face_embedding(normalize_face_lighting(face_crop))
    if new_emb is None:
        new_emb = face_match_helper.get_face_embedding(normalize_face_lighting(full_img_bgr))

    if new_emb is None:
        return False, "Lỗi: Không trích xuất được đặc trưng khuôn mặt.", {}

    target_dir = os.path.join(UPLOAD_DIR, save_folder)
    existing_file = resolve_local_photo_path(entity_id, save_folder, target_user["local_photo"] if target_user else None)

    # Bước 1: Kiểm tra chính chủ nếu đã có ảnh cũ
    if existing_file and os.path.exists(existing_file):
        old_img = cv2.imread(existing_file)
        if old_img is not None:
            old_emb = face_match_helper.get_face_embedding(normalize_face_lighting(old_img))
            if old_emb is not None:
                is_owner, owner_sim = face_match_helper.compare_faces(old_emb, new_emb)
                if not is_owner:
                    return False, f"Khuôn mặt không khớp với avatar hiện tại của sinh viên này! (Độ khớp: {float(owner_sim or 0.0) * 100:.1f}%)", {
                        "owner_mismatch": True,
                        "similarity": round(float(owner_sim or 0.0), 4)
                    }

    # Bước 2: Kiểm tra trùng khuôn mặt với sinh viên khác
    dup_res = check_if_face_already_exists(face_crop, entity_id, save_folder)
    if dup_res is None and face_crop.shape != full_img_bgr.shape:
        dup_res = check_if_face_already_exists(full_img_bgr, entity_id, save_folder)

    if dup_res is not None:
        duplicate_id, similarity = dup_res
        return False, f"❌ Gian lận: Khuôn mặt này đã được dùng bởi sinh viên mã: {duplicate_id}", {
            "duplicate_id": duplicate_id,
            "similarity": round(float(similarity), 4)
        }

    # Bước 3: Xóa file cũ và lưu thống nhất avatar_<id>.jpg
    for prefix in ("avatar_", "face_"):
        old_p = os.path.join(target_dir, f"{prefix}{entity_id}.jpg")
        if os.path.exists(old_p):
            try:
                os.remove(old_p)
            except Exception as e:
                logger.error(f"Lỗi xóa file cũ {old_p}: {e}")

    file_path = os.path.join(target_dir, f"avatar_{entity_id}.jpg")
    cv2.imwrite(file_path, face_crop, [int(cv2.IMWRITE_JPEG_QUALITY), 92])

    conn = get_db_connection()
    if save_folder == "students":
        conn.execute("UPDATE students SET photo_path = ? WHERE student_id = ?", (file_path, entity_id))
    else:
        conn.execute("UPDATE admin SET photo_path = ? WHERE admin_id = ?", (file_path, entity_id))
    conn.commit()
    conn.close()

    return True, f"Đăng ký khuôn mặt thành công cho sinh viên {full_name} ({entity_id})!", {"photo_path": file_path}


# ==================== API CHO TRANG WEB PHỤ (TEST) & WEB CHÍNH ====================

@app.get("/", response_class=HTMLResponse)
async def serve_home(request: Request):
    return templates.TemplateResponse(request=request, name="index.html")


@app.get("/favicon.ico", include_in_schema=False)
async def favicon():
    return Response(status_code=204)


@app.get("/health")
async def health_check():
    return {
        "status": "ONLINE",
        "database": os.path.exists(DB_FILE),
        "anti_spoof_model_loaded": anti_spoof_helper.is_model_loaded,
        "face_match_model_loaded": face_match_helper.is_model_loaded,
        "object_detector_loaded": spoof_object_detector.is_model_loaded,
        "deepfake_detector_loaded": deepfake_detector.is_model_loaded
    }


@app.get("/api/v1/users")
async def get_users():
    try:
        # Ẩn đường dẫn file nội bộ (local_photo) khỏi response để đảm bảo bảo mật
        safe_users = [
            {k: v for k, v in u.items() if k != "local_photo"}
            for u in fetch_all_users()
        ]
        return {"success": True, "users": safe_users}
    except Exception as e:
        return JSONResponse(status_code=500, content={"success": False, "message": str(e), "users": []})


@app.get("/api/v1/attendance-logs")
async def get_attendance_logs(limit: int = 30):
    conn = get_db_connection()
    rows = conn.execute("SELECT * FROM liveness_logs ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
    conn.close()
    return {"success": True, "logs": [dict(r) for r in rows]}


@app.get("/api/v1/liveness/challenge")
async def create_liveness_challenge(entity_id: Optional[str] = None):
    """Cấp Challenge Token dùng 1 lần kèm 3-4 màu ngẫu nhiên từ bộ 12 màu."""
    now = time.time()
    expired = [k for k, v in ACTIVE_CHALLENGES.items() if now - v["created_at"] > CHALLENGE_TTL_SECONDS]
    for k in expired:
        ACTIVE_CHALLENGES.pop(k, None)

    token = str(uuid.uuid4())
    colors = select_random_flash_colors()
    ACTIVE_CHALLENGES[token] = {
        "created_at": now,
        "used": False,
        "entity_id": entity_id,
        "colors": colors,
    }
    return {
        "success": True,
        "challenge_token": token,
        "ttl": CHALLENGE_TTL_SECONDS,
        "colors": colors,
    }


@app.post("/api/v1/liveness/verify-flash")
async def verify_liveness_flash(
        challenge_token: Optional[str] = Form(None),
        bbox_x: float = Form(0.25),
        bbox_y: float = Form(0.20),
        bbox_w: float = Form(0.50),
        bbox_h: float = Form(0.60),
        baseline_file: UploadFile = File(...),
        flash_files: List[UploadFile] = File(default=[]),
        red_flash_file: Optional[UploadFile] = File(None),
        blue_flash_file: Optional[UploadFile] = File(None),
):
    """
    Xác thực Liveness độc lập không phụ thuộc Database (dành cho Web tích hợp trực tiếp):
    Chỉ kiểm tra Challenge Token 1 lần + Flash 12 màu + MiniVision Anti-Spoofing.
    """
    # 1. Kiểm tra Challenge Token dùng 1 lần (Chặn Postman / Replay Attack)
    token_key = (challenge_token or "").strip()
    challenge = ACTIVE_CHALLENGES.get(token_key)
    now_ts = time.time()
    if not challenge or challenge["used"] or (now_ts - challenge["created_at"] > CHALLENGE_TTL_SECONDS):
        return JSONResponse(
            status_code=403,
            content={
                "success": False,
                "is_live": False,
                "message": "Phiên xác thực không hợp lệ hoặc đã hết hạn (Chặn Replay/Direct API)!",
            },
        )
    if now_ts - challenge["created_at"] < 1.2:
        return JSONResponse(
            status_code=403,
            content={
                "success": False,
                "is_live": False,
                "message": "Thời gian hoàn thành quá nhanh (nghi ngờ gọi API tự động)!",
            },
        )
    challenge["used"] = True

    if not is_valid_normalized_bbox(bbox_x, bbox_y, bbox_w, bbox_h):
        return JSONResponse(
            status_code=400,
            content={
                "success": False,
                "is_live": False,
                "message": "Tọa độ bbox không hợp lệ (yêu cầu chuẩn hóa trong miền [0..1])!",
            },
        )

    expected_colors: List[Dict[str, Any]] = challenge.get("colors") or []
    uploaded_flash = flash_files if flash_files else [f for f in (red_flash_file, blue_flash_file) if f is not None]

    try:
        img_base = decode_image(await baseline_file.read())
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "is_live": False, "message": str(ve)})

    if not expected_colors or len(uploaded_flash) != len(expected_colors):
        msg = f"Số lượng khung hình Flash không khớp phiên Challenge ({len(uploaded_flash)}/{len(expected_colors)})!"
        return JSONResponse(status_code=400, content={"success": False, "is_live": False, "message": msg})

    try:
        flash_imgs = [decode_image(await f.read()) for f in uploaded_flash]
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "is_live": False, "message": str(ve)})

    base_h, base_w = img_base.shape[:2]
    if base_h < 16 or base_w < 16:
        return JSONResponse(
            status_code=400,
            content={"success": False, "is_live": False, "message": "Kích thước ảnh quá nhỏ (tối thiểu 16x16 pixel)!"},
        )

    # 2. Chặn luồng ảnh tĩnh / đóng băng giữa các khung hình
    prev_img = img_base
    for img_f in flash_imgs:
        if img_base.shape != img_f.shape or prev_img.shape != img_f.shape:
            return JSONResponse(
                status_code=400,
                content={"success": False, "is_live": False, "message": "Kích thước khung hình không đồng nhất trong phiên Flash!"},
            )
        if float(np.mean(cv2.absdiff(img_base, img_f))) < 0.5:
            return JSONResponse(
                status_code=200,
                content={"success": False, "is_live": False, "message": "Phát hiện luồng ảnh tĩnh / lặp khung hình giả lập!"},
            )
        if float(np.mean(cv2.absdiff(prev_img, img_f))) < 0.35:
            return JSONResponse(
                status_code=200,
                content={"success": False, "is_live": False, "message": "Phát hiện khung hình bị đóng băng giữa các nhịp Flash!"},
            )
        prev_img = img_f

    # 3. Kiểm tra Flash 12 màu (đối chiếu biến thiên màu mặt vs phông nền)
    rgb_base_face = extract_face_core_rgb(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    rgb_base_bg = extract_background_rgb(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    flash_samples = [
        (
            color_cfg,
            extract_face_core_rgb(img_f, bbox_x, bbox_y, bbox_w, bbox_h),
            extract_background_rgb(img_f, bbox_x, bbox_y, bbox_w, bbox_h),
        )
        for color_cfg, img_f in zip(expected_colors, flash_imgs)
    ]
    flash_passed, shift_score, flash_msg = evaluate_multicolor_flash_cycle(rgb_base_face, rgb_base_bg, flash_samples)

    # 4. Kiểm tra MiniVision Anti-Spoofing (TFLite) trên vùng mặt mở rộng 2.7x
    if not anti_spoof_helper.is_model_loaded:
        return JSONResponse(
            status_code=503,
            content={
                "success": False,
                "is_live": False,
                "model_loaded": False,
                "message": "Mô hình MiniVision Anti-Spoofing chưa sẵn sàng trên Server!",
                "metrics": {
                    "shift_score": shift_score,
                    "flash_passed": flash_passed,
                    "colors_checked": len(expected_colors),
                },
            },
        )

    expanded_crop = crop_expanded_face_2_7x(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    anti_spoof_res = await asyncio.to_thread(anti_spoof_helper.classify_face, expanded_crop)

    metrics = {
        "real_score": round(anti_spoof_res.real_score, 3),
        "spoof_score": round(anti_spoof_res.spoof_score, 3),
        "shift_score": shift_score,
        "flash_passed": flash_passed,
        "anti_spoof_passed": anti_spoof_res.is_real,
        "anti_spoof_threshold": anti_spoof_helper.REAL_THRESHOLD,
        "colors_checked": len(expected_colors),
    }

    if not flash_passed:
        return JSONResponse(
            status_code=200,
            content={
                "success": False,
                "is_live": False,
                "model_loaded": True,
                "message": flash_msg,
                "metrics": metrics,
            },
        )

    if not anti_spoof_res.is_real:
        msg = f"Phát hiện video/ảnh giả mạo! (MiniVision Score: {anti_spoof_res.spoof_score:.2f})"
        return JSONResponse(
            status_code=200,
            content={
                "success": False,
                "is_live": False,
                "model_loaded": True,
                "message": msg,
                "metrics": metrics,
            },
        )

    return JSONResponse(
        status_code=200,
        content={
            "success": True,
            "is_live": True,
            "model_loaded": True,
            "message": "✅ Xác thực Liveness thành công!",
            "metrics": metrics,
        },
    )


@app.post("/api/v1/log-client-fail")
async def log_client_fail(
        entity_id: str = Form(...),
        folder: str = Form("students"),
        reason: str = Form(...)
):
    users = fetch_all_users()
    target = next((u for u in users if u["entity_id"] == entity_id and u["folder"] == folder), None)
    full_name = target["full_name"] if target else entity_id
    save_liveness_log(entity_id, folder, full_name, "FAILED", reason)
    return {"success": True}


@app.post("/api/v1/register-face")
async def register_face(
        entity_id: str = Form(...),
        folder: str = Form("students"),
        bbox_x: float = Form(0.25),
        bbox_y: float = Form(0.20),
        bbox_w: float = Form(0.50),
        bbox_h: float = Form(0.60),
        face_image: UploadFile = File(...)
):
    try:
        img_bgr = decode_image(await face_image.read())
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    try:
        face_region = crop_tight_face_1_0x(img_bgr, bbox_x, bbox_y, bbox_w, bbox_h)
        light_ok, light_msg = check_face_lighting(face_region)
        if not light_ok:
            return JSONResponse(status_code=200, content={"success": False, "message": light_msg})

        if detect_and_crop_face_static(img_bgr) is None:
            return JSONResponse(status_code=200, content={
                "success": False,
                "message": "Không tìm thấy khuôn mặt trong ảnh! Vui lòng thử lại."
            })
        success, message, extra = validate_and_save_photo(img_bgr, entity_id, folder, bbox_x, bbox_y, bbox_w, bbox_h)
        return JSONResponse(status_code=200, content={"success": success, "message": message, **extra})
    except Exception as e:
        logger.error(f"Lỗi register_face: {e}", exc_info=True)
        return JSONResponse(status_code=500, content={"success": False, "message": f" Lỗi Server: {str(e)}"})


@app.post("/api/v1/upload-student-photo")
async def upload_student_photo(
        entity_id: str = Form(...),
        folder: str = Form("students"),
        photo_file: UploadFile = File(...)
):
    try:
        img_bgr = decode_image(await photo_file.read())
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    try:
        if detect_and_crop_face_static(img_bgr) is None:
            light_ok, light_msg = check_face_lighting(img_bgr)
            if not light_ok:
                return JSONResponse(status_code=200, content={"success": False, "message": light_msg})
            return JSONResponse(status_code=200, content={
                "success": False,
                "message": "Không tìm thấy khuôn mặt trong ảnh này! Vui lòng chọn ảnh rõ mặt."
            })
        success, message, extra = validate_and_save_photo(img_bgr, entity_id, folder)
        return JSONResponse(status_code=200, content={"success": success, "message": message, **extra})
    except Exception as e:
        logger.error(f"Lỗi upload_student_photo: {e}", exc_info=True)
        return JSONResponse(status_code=500, content={"success": False, "message": f"Lỗi Server: {str(e)}"})


@app.post("/api/v1/verify-liveness")
async def verify_liveness(
        entity_id: str = Form(...),
        folder: str = Form("students"),
        subject_id: Optional[str] = Form(None),
        challenge_token: Optional[str] = Form(None),
        bbox_x: float = Form(0.25),
        bbox_y: float = Form(0.20),
        bbox_w: float = Form(0.50),
        bbox_h: float = Form(0.60),
        baseline_file: UploadFile = File(...),
        flash_files: List[UploadFile] = File(default=[]),
        red_flash_file: Optional[UploadFile] = File(None),
        blue_flash_file: Optional[UploadFile] = File(None),
        deepfake_frames: Optional[List[UploadFile]] = File(None)
):
    users = fetch_all_users()
    target_user = next((u for u in users if u["entity_id"] == entity_id and u["folder"] == folder), None)

    if target_user is None:
        msg = f"Không tìm thấy tài khoản {entity_id} trong hệ thống!"
        save_liveness_log(entity_id, folder, entity_id, "FAILED", msg)
        return JSONResponse(status_code=404, content={"success": False, "is_matched": False, "message": f" {msg}"})

    full_name = target_user["full_name"]
    registered_photo_path = target_user["local_photo"]

    if not registered_photo_path or not os.path.exists(registered_photo_path):
        msg = f"TỪ CHỐI ĐIỂM DANH: {full_name} chưa đăng ký ảnh đại diện mẫu!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=200, content={"success": False, "is_matched": False, "requires_registration": True, "message": f"❌ {msg}"})

    # 0a. Lớp 3: Kiểm tra Challenge Token dùng 1 lần (Chặn Postman / Replay Attack)
    challenge = ACTIVE_CHALLENGES.get(challenge_token or "")
    now_ts = time.time()
    if not challenge or challenge["used"] or (now_ts - challenge["created_at"] > CHALLENGE_TTL_SECONDS):
        msg = "Phiên xác thực không hợp lệ hoặc đã hết hạn (Chặn Replay/Direct API)!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=403, content={"success": False, "message": f"{msg}"})
    if challenge.get("entity_id") and challenge["entity_id"] != entity_id:
        msg = "Challenge Token không khớp tài khoản đang xác thực!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=403, content={"success": False, "message": f"{msg}"})
    if now_ts - challenge["created_at"] < 1.2:
        msg = "Thời gian hoàn thành quá nhanh (nghi ngờ gọi API tự động)!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=403, content={"success": False, "message": f"{msg}"})
    challenge["used"] = True

    expected_colors: List[Dict[str, Any]] = challenge.get("colors") or []
    uploaded_flash = flash_files if flash_files else [f for f in (red_flash_file, blue_flash_file) if f is not None]

    try:
        img_base = decode_image(await baseline_file.read())
        flash_imgs = [decode_image(await f.read()) for f in uploaded_flash]
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    if not expected_colors or len(flash_imgs) != len(expected_colors):
        msg = f"Số lượng khung hình Flash không khớp phiên Challenge ({len(flash_imgs)}/{len(expected_colors)})!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=400, content={"success": False, "message": f"{msg}"})

    # 0b. Lớp 4: Chặn luồng ảnh tĩnh / đóng băng giữa các khung hình
    prev_img = img_base
    for img_f in flash_imgs:

        if img_base.shape != img_f.shape or prev_img.shape != img_f.shape:
            msg = "Kích thước khung hình không đồng nhất trong phiên Flash!"
            save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
            return JSONResponse(status_code=400, content={"success": False, "message": f"{msg}"})
        
        if float(np.mean(cv2.absdiff(img_base, img_f))) < 0.5:
            msg = "Phát hiện luồng ảnh tĩnh / lặp khung hình giả lập!"
            save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
            return JSONResponse(status_code=200, content={"success": False, "message": f"{msg}"})
        
        if float(np.mean(cv2.absdiff(prev_img, img_f))) < 0.35:
            msg = "Phát hiện khung hình bị đóng băng giữa các nhịp Flash!"
            save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
            return JSONResponse(status_code=200, content={"success": False, "message": f"{msg}"})
        prev_img = img_f

    # 0c. Kiểm tra thiết bị điện tử / vật thể gian lận (Screen & Bezel Detection)
    obj_res = spoof_object_detector.detect_spoof_object(img_base)
    if obj_res.detected:
        msg = f"Phát hiện thiết bị điện tử / vật thể lạ trước Camera! ({obj_res.label})"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=200, content={"success": False, "message": f"{msg}"})

    # 1. Kiểm tra Flash 12 màu (đối chiếu biến thiên màu mặt vs phông nền)
    rgb_base_face = extract_face_core_rgb(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    rgb_base_bg = extract_background_rgb(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    flash_samples = [
        (
            color_cfg,
            extract_face_core_rgb(img_f, bbox_x, bbox_y, bbox_w, bbox_h),
            extract_background_rgb(img_f, bbox_x, bbox_y, bbox_w, bbox_h),
        )
        for color_cfg, img_f in zip(expected_colors, flash_imgs)
    ]

    flash_passed, shift_score, flash_msg = evaluate_multicolor_flash_cycle(rgb_base_face, rgb_base_bg, flash_samples)
    if not flash_passed:
        save_liveness_log(entity_id, folder, full_name, "FAILED", flash_msg, shift_score=shift_score)
        return JSONResponse(status_code=200, content={"success": False, "message": f"{flash_msg}"})

    #     # 2. Chạy SONG SONG MiniVision Anti-Spoofing (TFLite) & Deepfake 6ch (ONNX)
    expanded_crop = crop_expanded_face_2_7x(img_base, bbox_x, bbox_y, bbox_w, bbox_h)

    seq_frames: List[np.ndarray] = []
    if deepfake_frames:
        for df_file in deepfake_frames:
            try:
                seq_frames.append(decode_image(await df_file.read()))
            except Exception:
                pass
    # Fallback nếu gọi từ Swagger không gửi deepfake_frames
    if len(seq_frames) < 2:
        seq_frames = [img_base] + flash_imgs

    anti_spoof_res, deepfake_res = await asyncio.gather(
        asyncio.to_thread(anti_spoof_helper.classify_face, expanded_crop),
        asyncio.to_thread(
            deepfake_detector.evaluate_sequence,
            seq_frames,
            (bbox_x, bbox_y, bbox_w, bbox_h),
            1
        )
    )

    if not anti_spoof_res.is_real:
        msg = f"Phát hiện video/ảnh giả mạo! (MiniVision Score: {anti_spoof_res.spoof_score:.2f})"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg, real_score=anti_spoof_res.real_score, shift_score=shift_score)
        return JSONResponse(status_code=200, content={"success": False, "message": f"{msg}"})

    if deepfake_res.is_fake:
        msg = f"Phát hiện Deepfake! (Fake Score: {deepfake_res.fake_score:.2f})"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg, real_score=anti_spoof_res.real_score, shift_score=shift_score)
        return JSONResponse(status_code=200, content={"success": False, "message": f"{msg}"})

    # 3. So khớp MobileFaceNet 1:1
    ref_img = cv2.imread(registered_photo_path)
    face_current = get_face_crop_for_matching(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    emb_current = face_match_helper.get_face_embedding(normalize_face_lighting(face_current))
    emb_ref = face_match_helper.get_face_embedding(normalize_face_lighting(ref_img))

    matched, similarity = face_match_helper.compare_faces(emb_ref, emb_current)
    sim_val = float(similarity or 0.0)

    if not matched:
        msg = f"SAI KHUÔN MẶT! Không khớp với {full_name} (Độ giống: {sim_val * 100:.1f}%)"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg, real_score=anti_spoof_res.real_score, shift_score=shift_score, match_similarity=sim_val)
        return JSONResponse(status_code=200, content={"success": False, "is_matched": False, "message": f"❌ {msg}"})

    success_msg = f"✅ Xác thực thành công cho {full_name} (Độ giống: {sim_val * 100:.1f}%)"
    save_liveness_log(entity_id, folder, full_name, "PASSED", "Hợp lệ", real_score=anti_spoof_res.real_score, shift_score=shift_score, match_similarity=sim_val, subject_id=subject_id)
    return JSONResponse(status_code=200, content={
        "success": True,
        "is_matched": True,
        "message": success_msg,
        "metrics": {
            "real_score": round(anti_spoof_res.real_score, 3),
            "spoof_score": round(anti_spoof_res.spoof_score, 3),
            "deepfake_score": round(deepfake_res.fake_score, 4),
            "shift_score": shift_score,
            "match_similarity": round(sim_val, 4)
        }
    })


# ==================== API ĐỘC LẬP CHO CÁC MODEL AI ====================

@app.post("/api/v1/ai/detect-spoof-object")
async def api_detect_spoof_object(image: UploadFile = File(...)):
    """Quét thiết bị điện tử / vật thể lạ ở tần suất thấp (~2 FPS) từ Web Frontend."""
    try:
        img_bgr = decode_image(await image.read())
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"❌ {str(ve)}"})

    res = spoof_object_detector.detect_spoof_object(img_bgr)
    return {"success": True, "result": res.to_dict()}


@app.post("/api/v1/ai/detect-deepfake")
async def api_detect_deepfake(
        frames: List[UploadFile] = File(...),
        pair_gap: int = Form(1)
):
    """Test độc lập model deepfake_6ch.onnx với chuỗi từ 2 ảnh trở lên."""
    decoded = []
    for f in frames:
        try:
            decoded.append(decode_image(await f.read()))
        except ValueError:
            pass
    if len(decoded) <= pair_gap:
        return JSONResponse(status_code=400, content={"success": False, "message": "Cần ít nhất 2 ảnh để tạo cặp 6 kênh!"})
    res = deepfake_detector.evaluate_sequence(decoded, bbox=None, pair_gap=pair_gap)
    return {"success": True, "result": res.to_dict()}


@app.post("/api/v1/ai/anti-spoof")
async def api_anti_spoof(
        image: UploadFile = File(...),
        bbox_x: float = Form(0.25),
        bbox_y: float = Form(0.20),
        bbox_w: float = Form(0.50),
        bbox_h: float = Form(0.60)
):
    """Chạy độc lập model minivision_anti_spoof.tflite (tự kiểm tra khuôn mặt và crop 2.7x nếu có bbox)."""
    try:
        img_bgr = decode_image(await image.read())
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    if detect_and_crop_face_static(img_bgr) is None:
        return JSONResponse(status_code=200, content={
            "success": False,
            "has_face": False,
            "message": "❌ Không tìm thấy khuôn mặt trong ảnh!"
        })

    has_bbox = all(v is not None for v in (bbox_x, bbox_y, bbox_w, bbox_h))
    target = crop_expanded_face_2_7x(img_bgr, bbox_x, bbox_y, bbox_w, bbox_h) if has_bbox else img_bgr
    res = anti_spoof_helper.classify_face(target)
    return {"success": True, "has_face": True, "result": res.to_dict()}


@app.post("/api/v1/ai/face-match")
async def api_face_match(image1: UploadFile = File(...), image2: UploadFile = File(...)):
    """Chạy độc lập model mobile_face_net.tflite để so sánh 2 ảnh khuôn mặt."""
    try:
        img1 = decode_image(await image1.read())
        img2 = decode_image(await image2.read())
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    c1 = get_face_crop_for_matching(img1)
    c2 = get_face_crop_for_matching(img2)
    emb1 = face_match_helper.get_face_embedding(normalize_face_lighting(c1))
    emb2 = face_match_helper.get_face_embedding(normalize_face_lighting(c2))
    matched, similarity = face_match_helper.compare_faces(emb1, emb2)
    return {
        "success": True,
        "is_matched": matched,
        "similarity": round(float(similarity or 0.0), 4),
        "threshold": face_match_helper.MATCH_THRESHOLD
    }


@app.post("/api/v1/ai/check-duplicate")
async def api_check_duplicate(
        image: UploadFile = File(...),
        current_entity_id: str = Form(""),
        folder: str = Form("students")
):
    """Kiểm tra ảnh khuôn mặt có bị trùng với tài khoản khác trong hệ thống không."""
    try:
        img_bgr = decode_image(await image.read())
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f" {str(ve)}"})

    cropped = get_face_crop_for_matching(img_bgr)
    dup = check_if_face_already_exists(cropped, current_entity_id, folder)
    if dup:
        return {"success": True, "is_duplicate": True, "duplicate_id": dup[0], "similarity": round(dup[1], 4)}
    return {"success": True, "is_duplicate": False}


if __name__ == "__main__":
    import uvicorn
    uvicorn.run("main:app", host="0.0.0.0", port=8000, reload=True)
