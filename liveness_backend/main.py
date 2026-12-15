import os
import time
import uuid
import sqlite3
import logging
from datetime import datetime
from typing import Tuple, Optional, List, Dict, Any
import cv2
import numpy as np

from fastapi import FastAPI, Request, Response, File, UploadFile, Form
from fastapi.responses import HTMLResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from fastapi.templating import Jinja2Templates
from fastapi.middleware.cors import CORSMiddleware

from core.tflite_models import AntiSpoofHelper, FaceMatchHelper
#Import helper & khai báo đường dẫn 3 file model Video Deepfake
from core.deepfake_model import VideoDeepfakeHelper

# Cấu hình Logging
logging.basicConfig(level=logging.INFO, format="%(asctime)s - %(levelname)s - %(message)s")
logger = logging.getLogger("LivenessBackend")

# Đường dẫn tuyệt đối chuẩn (Đồng bộ với DatabaseHelper.java -> attendance.db)
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
DB_FILE = os.path.join(BASE_DIR, "attendance.db")
MODEL_PATH = os.path.join(BASE_DIR, "models", "minivision_anti_spoof.tflite")
FACE_MATCH_MODEL_PATH = os.path.join(BASE_DIR, "models", "mobile_face_net.tflite")

# [VIDEO AI - 1/6] Đường dẫn 3 file model Video Deepfake (ONNX, BlazeFace, config)
VIDEO_DEEPFAKE_MODEL_PATH = os.path.join(BASE_DIR, "models", "deepfake_6ch.onnx")
VIDEO_BLAZEFACE_MODEL_PATH = os.path.join(BASE_DIR, "models", "blaze_face_short_range.tflite")
VIDEO_DEPLOY_CONFIG_PATH = os.path.join(BASE_DIR, "models", "deploy_config.json")
UPLOAD_DIR = os.path.join(BASE_DIR, "uploads")

os.makedirs(os.path.join(UPLOAD_DIR, "students"), exist_ok=True)
os.makedirs(os.path.join(UPLOAD_DIR, "admins"), exist_ok=True)
os.makedirs(os.path.join(BASE_DIR, "models"), exist_ok=True)

app = FastAPI(
    title="Web Liveness Detection & Face Recognition API (1:1 Android Port)",
    description="Backend FastAPI đồng bộ 1:1 với AntiSpoofHelper, FaceMatchHelper, LivenessLogic, FaceCaptureActivity, AddStudentActivity, AdminDetailActivity và DatabaseHelper.",
    version="5.2.0"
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

# [VIDEO AI - 2/6] Khởi tạo model Video Deepfake 
video_deepfake_helper = VideoDeepfakeHelper(
    onnx_path = VIDEO_DEEPFAKE_MODEL_PATH,
    blazeface_path = VIDEO_BLAZEFACE_MODEL_PATH,
    config_path = VIDEO_DEPLOY_CONFIG_PATH,
)
haar_face_cascade = cv2.CascadeClassifier(cv2.data.haarcascades + "haarcascade_frontalface_default.xml")

# Lưu phiên Challenge Token dùng 1 lần (Lớp 3: Chống Postman / Replay Attack)
ACTIVE_CHALLENGES: Dict[str, Dict[str, Any]] = {}
CHALLENGE_TTL_SECONDS = 35  # Khớp timeout 25s của client + thời gian upload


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
            video_fake_prob REAL DEFAULT NULL,
            reason TEXT,
            timestamp TEXT
        )
    """)

    # [VIDEO AI - 3/6] Migration an toàn cho DB cũ chưa có cột video_fake_prob
    existing_cols = {r["name"] for r in cursor.execute("PRAGMA table_info(liveness_logs)").fetchall()}
    if "video_fake_prob" not in existing_cols:
        cursor.execute("ALTER TABLE liveness_logs ADD COLUMN video_fake_prob REAL DEFAULT NULL")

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
        subject_id: Optional[str] = None,
        video_fake_prob: Optional[float] = None  # [VIDEO AI - 3/6] Tham số ghi điểm Video AI vào log
):
    now = datetime.now()
    ts = now.strftime("%Y-%m-%d %H:%M:%S")
    conn = get_db_connection()
    conn.execute(
        """
        INSERT INTO liveness_logs (entity_id, folder, full_name, liveness_status, real_score, shift_score, match_similarity, video_fake_prob, reason, timestamp)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (entity_id, folder, full_name, status, real_score, shift_score, match_similarity, video_fake_prob, reason, ts)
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
    #  chuyển ảnh sang màu xám : haar cascade sử dựng đặc trưng độ sáng và độ tương phản để phát hiện khuôn mặt - giúp xử lý đơn giản hơn
    gray = cv2.cvtColor(img_bgr, cv2.COLOR_BGR2GRAY)

    # thuật toán haar cascade của open cv dùng tìm khuôn mặt
    faces = haar_face_cascade.detectMultiScale(gray, scaleFactor=1.1, minNeighbors=5, minSize=(60, 60))
    if len(faces) == 0:
        return None

    # chọn khuôn mặt lớn nhất : diện tích mặt : S = w * h => ưu tiên khuôn mặt chiếm diện tích lớn nhất trong ảnh
    x, y, w, h = max(faces, key=lambda f: f[2] * f[3])
    img_h, img_w, _ = img_bgr.shape

    # tính toán vùng crop mở rộng theo margin :
    # ex : w = 200 ; h = 250 ; margin = 0.35 -> padw = 200 * 0.35 = 70 => mở rộng trái phải 70px
    pad_w = int(w * margin)
    pad_h = int(h * (margin + 0.05))

    # xác định tọa độ vùng cắt
    # left 
    x1 = max(0, x - pad_w)
    y1 = max(0, y - pad_h)
    # right
    x2 = min(img_w, x + w + pad_w)
    y2 = min(img_h, y + h + pad_h)

    cropped = img_bgr[y1:y2, x1:x2]
    return cropped if cropped.size > 0 else img_bgr


# ==============
def get_face_crop_for_matching(img_bgr: np.ndarray, bx: Optional[float] = None, by: Optional[float] = None, bw: Optional[float] = None, bh: Optional[float] = None) -> np.ndarray:
    """Thống nhất 1 hàm cắt ảnh chuẩn (margin=0.20) cho cả Đăng ký, Upload, Check-duplicate và Xác thực."""
    
    if img_bgr is None or img_bgr.size == 0:
        return img_bgr
    # margin hiện tại ở đây 0.20 => lấy khuôn mặt gọn hơn  
    cropped_haar = detect_and_crop_face_static(img_bgr, margin=0.20)

    # khi haar cascade tìm được mặt, hàm k sử dụng bx, by, bw, bh nữa 
    if cropped_haar is not None and cropped_haar.size > 0:
        return cropped_haar
    
    # nếu haar cascade k tìm được khuôn mặt thì kiểm tra xem đủ bounding box k
    if all(v is not None for v in (bx, by, bw, bh)):
        return crop_tight_face_1_0x(img_bgr, bx, by, bw, bh)
    return img_bgr 

# -------------
# <65 : quá tối - 65->255 : đạt - > 255 ngưỡng sáng tối đa 
def check_face_lighting(face_bgr: np.ndarray, min_brightness: float = 65.0, max_brightness: float = 225.0) -> Tuple[bool, str]:
   
    # chuyển đổi ko gian màu : Y độ sáng - Cr thông tin màu đỏ - Cb thông tin xanh dương
    ycrcb = cv2.cvtColor(face_bgr, cv2.COLOR_BGR2YCrCb)
    # độ sáng trung bình
    mean_luma = float(np.mean(ycrcb[:, :, 0]))

    # kiểm tra ánh sáng của ảnh :
    if mean_luma < min_brightness:
        return False, f"Ánh sáng quá yếu ({mean_luma:.0f}/255)! Vui lòng bật đèn hoặc đến nơi đủ sáng rồi thử lại."
    
    if mean_luma > max_brightness:
        return False, f"Ánh sáng quá chói ({mean_luma:.0f}/255)! Vui lòng tránh ngược sáng hoặc giảm độ chói."
    return True, "OK"

# ---------------

# cân bằng ánh sáng
def normalize_face_lighting(face_bgr: np.ndarray) -> np.ndarray:
    if face_bgr is None or face_bgr.size == 0:
        return face_bgr
    
    # chuyển đổi không gian màu
    lab = cv2.cvtColor(face_bgr, cv2.COLOR_BGR2LAB) # BGR --> LAB: L : độ sáng - A : trục green - red - B: trục blue - yellow
    # tách 3 kênh màu
    l_ch, a_ch, b_ch = cv2.split(lab)

    # khởi tạo CLAHE :2.0 giới hạn mức tăng tương phản tránh khuếch đại quá mức 
    # 8,8 : chia ảnh thành các vùng nhỏ 8x8 để xử lý cục bộ 
    clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))

    # cân bằng kênh sáng - áp dụng CLAHE kênh L
    l_norm = clahe.apply(l_ch)

    # ghép ảnh
    merged = cv2.merge((l_norm, a_ch, b_ch))
    return cv2.cvtColor(merged, cv2.COLOR_LAB2BGR) #chuyển về BGR

# cắt khuôn mặt sát bouding box : hàm này không mở rộng xung quanh khuôn mặt
def crop_tight_face_1_0x(img_bgr: np.ndarray, bx: float, by: float, bw: float, bh: float) -> np.ndarray:
    # lấy kích thước ảnh
    h, w, _ = img_bgr.shape

    # giới hạn tọa độ kích thước ảnh - chuyển tọa độ ảnh thành pixel
    x1, y1 = int(max(0, bx * w)), int(max(0, by * h))
    x2, y2 = int(min(w, (bx + bw) * w)), int(min(h, (by + bh) * h))

    # kiểm tra kích thước vùng cắt : nếu <10pixel k cắt - trả ảnh gốc
    if x2 - x1 < 10 or y2 - y1 < 10:
        return img_bgr
    
    cropped = img_bgr[y1:y2, x1:x2]
    return cropped if cropped.size > 0 else img_bgr

# mở rộng khuôn mặt - boundingbox - mở rộng vùng cắt lên 2.7 lần
def crop_expanded_face_2_7x(img_bgr: np.ndarray, bx: float, by: float, bw: float, bh: float) -> np.ndarray:
    h, w, _ = img_bgr.shape

    # tính tâm bouding box 
    cx, cy = (bx + bw / 2.0) * w, (by + bh / 2.0) * h

    # bán kính vùng cắt
    max_dim = max(bw * w, bh * h) * 2.7 / 2.0

    # tính tọa độ 
    x1, y1 = int(max(0, cx - max_dim)), int(max(0, cy - max_dim))
    x2, y2 = int(min(w, cx + max_dim)), int(min(h, cy + max_dim))

    # cắt ảnh
    cropped = img_bgr[y1:y2, x1:x2]
    return cropped if cropped.size > 0 else img_bgr


def extract_face_core_rgb(img_bgr: np.ndarray, bx: float, by: float, bw: float, bh: float) -> Tuple[float, float, float]:
    h, w, _ = img_bgr.shape

    # xác định vùng trung tâm khuôn mặt
    x1 = int(max(0, (bx + 0.22 * bw) * w))
    y1 = int(max(0, (by + 0.22 * bh) * h))

    x2 = int(min(w, (bx + 0.78 * bw) * w))
    y2 = int(min(h, (by + 0.78 * bh) * h))

    # kiểm tra kích thước vùng trung tâm
    if x2 - x1 < 8 or y2 - y1 < 8:
        x1, y1, x2, y2 = int(w * 0.35), int(h * 0.35), int(w * 0.65), int(h * 0.65)
    # cắt vùng trung tâm
    core = img_bgr[y1:y2, x1:x2]

    # màu trung bình BGR
    mean_bgr = np.mean(core, axis=(0, 1))
    return float(mean_bgr[2]), float(mean_bgr[1]), float(mean_bgr[0]) # BGR

# kiếm tra phản xạ ánh sáng
def evaluate_red_blue_ratio_cycle(
        rgb_base: Tuple[float, float, float],
        rgb_red: Tuple[float, float, float],
        rgb_blue: Tuple[float, float, float]
) -> Tuple[bool, float, str]:
    r_red, g_red, b_red = rgb_red
    r_blue, g_blue, b_blue = rgb_blue
    r_base, _, b_base = rgb_base

    # kiểm tra độ chói : Y = 0.299R + 0.587G + 0.114B
    if (0.299 * r_red + 0.587 * g_red + 0.114 * b_red) > 240.0 and (0.299 * r_blue + 0.587 * g_blue + 0.114 * b_blue) > 240.0:
        return False, 0.0, "Phát hiện độ chói đèn nền màn hình quá cao"

    # tỉ lệ màu đỏ / xanh 
    ratio_red = r_red / (b_red + 1.0)
    ratio_blue = r_blue / (b_blue + 1.0)
    shift = ratio_red - ratio_blue

    # chuẩn hóa tỷ lệ màu
    sum_red = r_red + g_red + b_red + 1e-3
    sum_blue = r_blue + g_blue + b_blue + 1e-3
    norm_r = (r_red / sum_red) - (r_blue / sum_blue)
    norm_b = (b_blue / sum_blue) - (b_red / sum_red)

    passed = (
            (shift >= 0.008)
            and (norm_r >= 0.0010)
            and (norm_b >= 0.0010)
            and (ratio_red > ratio_blue) # tỉ lệ đỏ / xanh trong ảnh đỏ phải lớn hơn ảnh xanh
            and ((r_red - r_base) >= -2.0) # kênh đỏ của ảnh đỏ k dc giảm quá 2 so với ảnh ban đầu
            and ((b_blue - b_base) >= -2.0) # kênh xanh của ảnh xanh k được giảm quá 2 so với ảnh ban đầu
    )
    if not passed:
        return False, round(shift, 4), "Phát hiện video giả mạo! (Không đạt phản xạ ánh sáng Flash)"
    return True, round(shift, 4), "Hợp lệ"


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
        return False, f"Gian lận: Khuôn mặt này đã được dùng bởi sinh viên mã: {duplicate_id}", {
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

# kiểm tra nhanh trên trình duyệt / swagger check cả 2 model mới 
@app.get("/favicon.ico", include_in_schema=False)
async def favicon():
    return Response(status_code=204)


# [VIDEO AI - 4/6] Bổ sung trạng thái nạp model Video Deepfake & BlazeFace vào /health
@app.get("/health")
async def health_check():
    return {
        "status": "ONLINE",
        "database": os.path.exists(DB_FILE),
        "anti_spoof_model_loaded": anti_spoof_helper.is_model_loaded,
        "face_match_model_loaded": face_match_helper.is_model_loaded,
        "video_deepfake_model_loaded": video_deepfake_helper.is_model_loaded,
        "blazeface_model_loaded": video_deepfake_helper.is_blazeface_loaded,
        "video_recommended_frames": video_deepfake_helper.recommended_frames,
        "video_threshold": video_deepfake_helper.threshold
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
async def create_liveness_challenge():
    """Cấp Challenge Token dùng 1 lần (Lớp 3: Chống gọi thẳng API bằng Postman / Replay Attack)."""
    now = time.time()
    expired = [k for k, v in ACTIVE_CHALLENGES.items() if now - v["created_at"] > CHALLENGE_TTL_SECONDS]
    for k in expired:
        ACTIVE_CHALLENGES.pop(k, None)

    token = str(uuid.uuid4())
    ACTIVE_CHALLENGES[token] = {"created_at": now, "used": False}
    return {"success": True, "challenge_token": token, "ttl": CHALLENGE_TTL_SECONDS}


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
        return JSONResponse(status_code=400, content={"success": False, "message": f" {str(ve)}"})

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
        return JSONResponse(status_code=500, content={"success": False, "message": f"Lỗi Server: {str(e)}"})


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
        red_flash_file: UploadFile = File(...),
        blue_flash_file: UploadFile = File(...),

        # [VIDEO AI - 5/6] Nhận chuỗi khung hình từ webcam Web
        video_frames: Optional[List[UploadFile]] = File(default=None)  
):
    users = fetch_all_users()
    target_user = next((u for u in users if u["entity_id"] == entity_id and u["folder"] == folder), None)

    if target_user is None:
        msg = f"Không tìm thấy tài khoản {entity_id} trong hệ thống!"
        save_liveness_log(entity_id, folder, entity_id, "FAILED", msg)
        return JSONResponse(status_code=404, content={"success": False, "is_matched": False, "message": f"{msg}"})

    full_name = target_user["full_name"]
    registered_photo_path = target_user["local_photo"]

    if not registered_photo_path or not os.path.exists(registered_photo_path):
        msg = f"TỪ CHỐI ĐIỂM DANH: {full_name} chưa đăng ký ảnh đại diện mẫu!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=200, content={"success": False, "is_matched": False, "requires_registration": True, "message": f"❌ {msg}"})

    try:
        img_base = decode_image(await baseline_file.read())
        img_red = decode_image(await red_flash_file.read())
        img_blue = decode_image(await blue_flash_file.read())
        decoded_video_frames: List[np.ndarray] = []
        if video_frames:
            for vf in video_frames:
                raw_bytes = await vf.read()
                if raw_bytes:
                    decoded_video_frames.append(decode_image(raw_bytes))
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    # 0a. Lớp 3: Kiểm tra Challenge Token dùng 1 lần (Chặn Postman / Replay Attack)
    challenge = ACTIVE_CHALLENGES.get(challenge_token or "")
    if not challenge or challenge["used"] or (time.time() - challenge["created_at"] > CHALLENGE_TTL_SECONDS):
        msg = "Phiên xác thực không hợp lệ hoặc đã hết hạn (Chặn Replay/Direct API)!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
        return JSONResponse(status_code=403, content={"success": False, "message": f"{msg}"})
    challenge["used"] = True
    
    # 0b. Lớp 4: Chặn luồng ảnh tĩnh / đóng băng (3 frame gần như giống hệt nhau từng pixel)
    if img_base.shape == img_red.shape and img_base.shape == img_blue.shape:
        diff_rb = float(np.mean(cv2.absdiff(img_base, img_red)))
        diff_bb = float(np.mean(cv2.absdiff(img_base, img_blue)))
        if diff_rb < 0.5 or diff_bb < 0.5:
            msg = "Phát hiện luồng ảnh tĩnh / lặp khung hình giả lập!"
            save_liveness_log(entity_id, folder, full_name, "FAILED", msg)
            return JSONResponse(status_code=200, content={"success": False, "message": f"{msg}"})

    # 1. Kiểm tra Flash Red/Blue
    rgb_base = extract_face_core_rgb(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    rgb_red = extract_face_core_rgb(img_red, bbox_x, bbox_y, bbox_w, bbox_h)
    rgb_blue = extract_face_core_rgb(img_blue, bbox_x, bbox_y, bbox_w, bbox_h)

    flash_passed, shift_score, flash_msg = evaluate_red_blue_ratio_cycle(rgb_base, rgb_red, rgb_blue)

    if not flash_passed:
        save_liveness_log(entity_id, folder, full_name, "FAILED", flash_msg, shift_score=shift_score)
        return JSONResponse(status_code=200, content={"success": False, "message": f"{flash_msg}"})

    # 2a. Kiểm tra MiniVision Anti-Spoofing (chấm chặt trên khung 2.7x chuẩn MiniVision)
    expanded_crop = crop_expanded_face_2_7x(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    anti_spoof_res = anti_spoof_helper.classify_face(expanded_crop)

    # [VIDEO AI - 5/6] 2b. Kiểm tra Video Deepfake AI (6 kênh RGB + |I(t)-I(t-k)| trên chuỗi khung hình webcam)
    video_res = None
    video_fake_prob: Optional[float] = None
    video_metrics: Dict[str, Any] = {"video_checked": False}

    if len(decoded_video_frames) == 1:
        msg = "Chuỗi khung hình Video AI không đủ (cần tối thiểu 2 frame)!"
        save_liveness_log(entity_id, folder, full_name, "FAILED", msg, real_score=anti_spoof_res.real_score, shift_score=shift_score)
        return JSONResponse(status_code=200, content={"success": False, "message": msg})

    if len(decoded_video_frames) >= 2:
        video_res = video_deepfake_helper.analyze_frames(
            decoded_video_frames,
            fallback_bbox=(bbox_x, bbox_y, bbox_w, bbox_h)
        )
        video_fake_prob = round(video_res.fake_prob, 4)
        video_metrics = {
            "video_checked": True,
            "video_is_real": video_res.is_real,
            "video_fake_prob": video_fake_prob,
            "video_real_score": round(video_res.real_prob, 4),
            "video_threshold": round(video_res.threshold, 4),
            "video_frames_used": video_res.num_frames,
            "video_pairs_used": video_res.num_pairs,
            "video_inference_ms": round(video_res.inference_ms, 2),
        }

    # [VIDEO AI - 5/6] 2c. Kết hợp MiniVision + Video AI (AND: cả 2 mô hình đều phải xác nhận người thật)
    base_metrics = {
        "real_score": round(anti_spoof_res.real_score, 3),
        "spoof_score": round(anti_spoof_res.spoof_score, 3),
        "shift_score": shift_score,
        **video_metrics,
        "combined_passed": bool(anti_spoof_res.is_real and (video_res is None or video_res.is_real)),
    }

    if not anti_spoof_res.is_real:
        msg = f"Phát hiện video/ảnh giả mạo (MiniVision Score: {anti_spoof_res.spoof_score:.2f})"
        save_liveness_log(
            entity_id, folder, full_name, "FAILED", msg,
            real_score=anti_spoof_res.real_score, shift_score=shift_score, video_fake_prob=video_fake_prob
        )
        return JSONResponse(status_code=200, content={"success": False, "message": msg, "metrics": base_metrics})

    if video_res is not None and not video_res.is_real:
        if not video_res.has_face:
            msg = video_res.error or "Không phát hiện đủ khuôn mặt trong chuỗi khung hình Video AI!"
        else:
            msg = (
                f"Phát hiện video AI / Deepfake giả mạo! "
                f"(FakeProb: {video_res.fake_prob:.2f} >= {video_res.threshold:.2f})"
            )
        save_liveness_log(
            entity_id, folder, full_name, "FAILED", msg,
            real_score=anti_spoof_res.real_score, shift_score=shift_score, video_fake_prob=video_fake_prob
        )
        return JSONResponse(status_code=200, content={"success": False, "message": msg, "metrics": base_metrics})

    # 3. So khớp MobileFaceNet 1:1 (1.0x Tight Crop + chuẩn hóa ánh sáng CLAHE)
    ref_img = cv2.imread(registered_photo_path)
    face_current = get_face_crop_for_matching(img_base, bbox_x, bbox_y, bbox_w, bbox_h)
    emb_current = face_match_helper.get_face_embedding(normalize_face_lighting(face_current))
    emb_ref = face_match_helper.get_face_embedding(normalize_face_lighting(ref_img))

    matched, similarity = face_match_helper.compare_faces(emb_ref, emb_current)
    sim_val = float(similarity or 0.0)
    base_metrics["match_similarity"] = round(sim_val, 4)

    if not matched:
        msg = f"SAI KHUÔN MẶT! Không khớp với {full_name} (Độ giống: {sim_val * 100:.1f}%)"
        save_liveness_log(
            entity_id, folder, full_name, "FAILED", msg,
            real_score=anti_spoof_res.real_score, shift_score=shift_score,
            match_similarity=sim_val, video_fake_prob=video_fake_prob
        )
        return JSONResponse(status_code=200, content={"success": False, "is_matched": False, "message": f"{msg}", "metrics": base_metrics})

    success_msg = f"Xác thực thành công cho {full_name} (Độ giống: {sim_val * 100:.1f}%)"
    save_liveness_log(
        entity_id, folder, full_name, "PASSED", "Hợp lệ",
        real_score=anti_spoof_res.real_score, shift_score=shift_score,
        match_similarity=sim_val, subject_id=subject_id, video_fake_prob=video_fake_prob
    )
    return JSONResponse(status_code=200, content={
        "success": True,
        "is_matched": True,
        "message": success_msg,
        "metrics": base_metrics
    })


# ==================== API ĐỘC LẬP CHO CÁC MODEL ====================

# [VIDEO AI - 6/6] API độc lập để test riêng model Video Deepfake trên Swagger / benchmark
@app.post("/api/v1/ai/video-deepfake")
async def api_video_deepfake(
        frames: List[UploadFile] = File(...),
        bbox_x: Optional[float] = Form(None),
        bbox_y: Optional[float] = Form(None),
        bbox_w: Optional[float] = Form(None),
        bbox_h: Optional[float] = Form(None)
):
    # Chạy độc lập model Video Deepfake ONNX (deepfake_6ch.onnx + BlazeFace) trên chuỗi khung hình [10 Frames]
    if len(frames) < 2:
        return JSONResponse(status_code=400, content={
            "success": False,
            "message": f"Cần tối thiểu 2 khung hình (khuyến nghị {video_deepfake_helper.recommended_frames} frame)."
        })

    decoded: List[np.ndarray] = []
    try:
        for f in frames:
            decoded.append(decode_image(await f.read()))
    except ValueError as ve:
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    fallback_bbox = None
    if all(v is not None for v in (bbox_x, bbox_y, bbox_w, bbox_h)):
        fallback_bbox = (float(bbox_x), float(bbox_y), float(bbox_w), float(bbox_h))

    res = video_deepfake_helper.analyze_frames(decoded, fallback_bbox=fallback_bbox)
    return {
        "success": bool(res.has_face and res.error is None),
        "has_face": res.has_face,
        "result": res.to_dict()
    }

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

    # Kiểm tra có khuôn mặt trong ảnh hay không
    if detect_and_crop_face_static(img_bgr) is None:
        return JSONResponse(status_code=200, content={
            "success": False,
            "has_face": False,
            "message": " Không tìm thấy khuôn mặt trong ảnh!"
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
        return JSONResponse(status_code=400, content={"success": False, "message": f"{str(ve)}"})

    # Đồng bộ margin 20% với lúc upload/đăng ký để tránh lệch embedding
    cropped = get_face_crop_for_matching(img_bgr)
    dup = check_if_face_already_exists(cropped, current_entity_id, folder)
    if dup:
        return {"success": True, "is_duplicate": True, "duplicate_id": dup[0], "similarity": round(dup[1], 4)}
    return {"success": True, "is_duplicate": False}


if __name__ == "__main__":
    import uvicorn
    uvicorn.run("main:app", host="0.0.0.0", port=8000, reload=True)