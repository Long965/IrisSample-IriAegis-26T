import csv
import base64
import binascii
import hashlib
import hmac
import io
import os
import secrets
import re
import smtplib
import ssl
import time
from email.message import EmailMessage
from datetime import date, datetime, time as clock_time, timedelta, timezone
from functools import wraps
from uuid import UUID
import redis
from rq import Queue
from rq.job import Job
from rq.exceptions import NoSuchJobError
from flask import Blueprint, current_app, g, jsonify, request
from sqlalchemy.exc import IntegrityError, DataError, ProgrammingError

from app import db
from app.models import Admin, CheckinHistory, EmailRecipient, Enrollment, Student, StudentFace512, Subject
from app.auth import (
    ACCESS_TOKEN_EXPIRES,
    create_jwt_token,
    decode_jwt_token,
    extract_bearer_token,
    hash_checkin_password_if_needed,
    hash_password,
    verify_password,
)
from app.csv_validation import EMAIL, valid_contact
from app.face_recognition import (MAX_UPLOAD_BYTES, FaceUnavailable, InvalidFace, avatar_jpeg,
                                  decode_image, enrollment_dimension, get_model, matches)
from app.repositories.sync_repository import SyncRepository, TABLE_NAME_ALIASES
from app.reports import deliver_report, selected_addresses
from app.tasks import process_csv_import, resolve_csv_import_type

api_bp = Blueprint("api_v1", __name__)


def error_response(code: str, message: str, status_code: int = 400, details: dict = None):
    body = {
        "error": {
            "code": code,
            "message": message,
        }
    }
    if details is not None:
        body["error"]["details"] = details
    return jsonify(body), status_code


def _get_redis_conn():
    redis_url = os.getenv("REDIS_URL", "redis://redis:6379/0")
    return redis.from_url(redis_url)


def _limit_key(action: str, identity: str) -> str:
    client = request.remote_addr or "unknown"
    digest = hashlib.sha256(f"{client}:{identity.lower()}".encode("utf-8")).hexdigest()
    return f"auth_limit:{action}:{digest}"


def _is_rate_limited(action: str, identity: str, limit: int) -> bool:
    try:
        raw = _get_redis_conn().get(_limit_key(action, identity))
        return raw is not None and int(raw) > limit
    except (redis.RedisError, ValueError):
        return False


def _rate_limited(action: str, identity: str, limit: int, window_seconds: int) -> bool:
    try:
        conn = _get_redis_conn()
        key = _limit_key(action, identity)
        count = conn.incr(key)
        if count == 1:
            conn.expire(key, window_seconds)
        return count > limit
    except redis.RedisError:
        # Login remains available if the optional rate-limit store is down.
        return False


def _clear_login_limit(identity: str) -> None:
    try:
        _get_redis_conn().delete(_limit_key("login", identity))
    except redis.RedisError:
        pass


def _reset_smtp_config():
    login = os.getenv("BREVO_SMTP_LOGIN", "")
    key = os.getenv("BREVO_SMTP_KEY", "")
    sender = os.getenv("BREVO_SENDER_EMAIL", "")
    if not login or not key or not sender:
        return None
    return login, key, sender


def _send_reset_email(email, code, smtp_config):
    login, key, sender = smtp_config
    message = EmailMessage()
    message["From"] = sender
    message["To"] = email
    message["Subject"] = "Mã đặt lại mật khẩu Iris Sample"
    message.set_content(f"Mã đặt lại mật khẩu của bạn: {code}\nMã hết hạn sau 2 phút.")
    with smtplib.SMTP("smtp-relay.brevo.com", 587, timeout=15) as smtp:
        smtp.starttls(context=ssl.create_default_context())
        smtp.login(login, key)
        smtp.send_message(message)


def send_report_email():
    if g.current_admin.role != "SUPER_ADMIN":
        return error_response("FORBIDDEN", "Chỉ Super Admin được gửi báo cáo email.", 403)
    config = _reset_smtp_config()
    if config is None:
        return error_response("EMAIL_NOT_CONFIGURED", "Máy chủ chưa cấu hình gửi email.", 503)
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return error_response("INVALID_JSON", "Dữ liệu email không hợp lệ.", 400)
    recipients = data.get("recipients")
    subject = data.get("subject")
    html = data.get("html")
    encoded = data.get("csv_base64")
    if (not isinstance(recipients, list) or not 1 <= len(recipients) <= 20
            or any(not isinstance(e, str) or EMAIL.fullmatch(e) is None for e in recipients)
            or not isinstance(subject, str) or not 1 <= len(subject) <= 200
            or "\r" in subject or "\n" in subject
            or not isinstance(html, str) or not 1 <= len(html) <= 100_000
            or not isinstance(encoded, str) or len(encoded) > 3_000_000):
        return error_response("VALIDATION_ERROR", "Người nhận hoặc nội dung email không hợp lệ.", 422)
    try:
        csv_bytes = base64.b64decode(encoded, validate=True)
    except (binascii.Error, ValueError):
        return error_response("VALIDATION_ERROR", "File CSV không hợp lệ.", 422)
    if len(csv_bytes) > 2_000_000:
        return error_response("VALIDATION_ERROR", "File CSV vượt quá 2 MB.", 422)
    unique_recipients = []
    seen_recipients = set()
    for address in recipients:
        key = address.casefold()
        if key not in seen_recipients:
            seen_recipients.add(key)
            unique_recipients.append(address)
    recipients = unique_recipients
    login, key, sender = config
    message = EmailMessage()
    message["From"] = sender
    message["To"] = ", ".join(recipients)
    message["Subject"] = subject
    message.add_alternative(html, subtype="html")
    message.add_attachment(csv_bytes, maintype="text", subtype="csv", filename="attendance.csv")
    try:
        with smtplib.SMTP("smtp-relay.brevo.com", 587, timeout=15) as smtp:
            smtp.starttls(context=ssl.create_default_context())
            smtp.login(login, key)
            smtp.send_message(message)
    except (OSError, smtplib.SMTPException):
        return error_response("EMAIL_SEND_FAILED", "Không gửi được email báo cáo.", 503)
    return jsonify({"sent": True}), 200


def send_account_notification():
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return error_response("INVALID_JSON", "Dữ liệu email không hợp lệ.", 400)
    event = data.get("event")
    recipient = data.get("recipient")
    name = data.get("name")
    details = data.get("details", "")
    subjects = {
        "account_created": "Tài khoản Admin đã được tạo",
        "student_account_created": "Tài khoản sinh viên IriAegis đã được tạo",
        "account_updated": "Thông tin tài khoản đã được cập nhật",
        "account_deleted": "Tài khoản Admin đã bị xóa",
        "profile_updated": "Thông tin tài khoản đã được cập nhật",
    }
    if event == "profile_updated":
        recipient = g.current_admin.email
    if (not isinstance(event, str) or event not in subjects
            or not isinstance(recipient, str)
            or EMAIL.fullmatch(recipient) is None
            or not isinstance(name, str) or not 1 <= len(name.strip()) <= 200
            or not isinstance(details, str) or len(details) > 1000):
        return error_response("VALIDATION_ERROR", "Nội dung thông báo không hợp lệ.", 422)
    if event != "profile_updated" and g.current_admin.role != "SUPER_ADMIN":
        return error_response("FORBIDDEN", "Chỉ Super Admin được thông báo thay đổi tài khoản.", 403)
    config = _reset_smtp_config()
    if config is None:
        return error_response("EMAIL_NOT_CONFIGURED", "Máy chủ chưa cấu hình gửi email.", 503)
    login, key, sender = config
    message = EmailMessage()
    message["From"] = sender
    message["To"] = recipient
    message["Subject"] = subjects[event] + " - Iris Sample"
    message.set_content(f"Xin chào {name.strip()},\n\n{subjects[event]}.\n{details}\n\nIris Sample")
    try:
        with smtplib.SMTP("smtp-relay.brevo.com", 587, timeout=15) as smtp:
            smtp.starttls(context=ssl.create_default_context())
            smtp.login(login, key)
            smtp.send_message(message)
    except (OSError, smtplib.SMTPException):
        return error_response("EMAIL_SEND_FAILED", "Không gửi được email thông báo.", 503)
    return jsonify({"sent": True}), 200


def _valid_reset_token(admin, code):
    if not admin or not isinstance(code, str) or not admin.reset_token or not admin.expire_at:
        return False
    if int(time.time() * 1000) > admin.expire_at:
        return False
    digest = hashlib.sha256(code.encode("utf-8")).hexdigest()
    return hmac.compare_digest(digest, admin.reset_token)


def _sync_change_rows(payload):
    changes = payload.get("changes", payload)
    if isinstance(changes, list):
        for change in changes:
            if not isinstance(change, dict):
                continue
            table = TABLE_NAME_ALIASES.get(str(change.get("table_name", "")).lower())
            if table:
                yield (table[0], str(change.get("operation", "UPDATE")).upper(),
                       change.get("payload") if isinstance(change.get("payload"), dict) else {},
                       change.get("uuid"))
    elif isinstance(changes, dict):
        for table_name, rows in changes.items():
            table = TABLE_NAME_ALIASES.get(table_name)
            if table and isinstance(rows, list):
                for row in rows:
                    if isinstance(row, dict):
                        yield (table[0], "DELETE" if row.get("deleted_at") else "UPDATE",
                               row, row.get("uuid"))


def require_sync_access(view):
    @wraps(view)
    def wrapped(*args, **kwargs):
        token = extract_bearer_token()
        if not token:
            return error_response("MISSING_TOKEN", "Thiếu access token.", 401)
        try:
            payload = decode_jwt_token(token, expected_type="access")
        except ValueError as exc:
            return error_response("INVALID_TOKEN", str(exc), 401)
        admin = Admin.query.filter_by(admin_id=payload.get("sub"), deleted_at=None).first()
        if admin is None:
            return error_response("INVALID_TOKEN", "Tài khoản không còn hoạt động.", 401)
        g.current_admin = admin
        return view(*args, **kwargs)
    return wrapped


api_bp.add_url_rule("/email/report", view_func=require_sync_access(send_report_email), methods=["POST"])
api_bp.add_url_rule("/email/account-notification",
                    view_func=require_sync_access(send_account_notification), methods=["POST"])


@api_bp.route("/health", methods=["GET"])
def health_check():
    return jsonify({"status": "healthy"}), 200


@api_bp.route("/auth/login", methods=["POST"])
def auth_login():
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return error_response(
            "INVALID_JSON",
            "Body request phải là JSON hợp lệ chứa email (hoặc username) và password.",
            400,
        )

    identifier = data.get("email") or data.get("username") or data.get("admin_id") or ""
    password = data.get("password") or ""

    if not isinstance(identifier, str) or not isinstance(password, str):
        return error_response("VALIDATION_ERROR", "Email và password phải là chuỗi.", 422)

    identifier = identifier.strip()
    if not identifier or not password:
        return error_response(
            "VALIDATION_ERROR",
            "Vui lòng cung cấp đầy đủ email (hoặc username) và password.",
            422,
        )


    if _is_rate_limited("login", identifier, 10):
        return error_response("RATE_LIMITED", "Quá nhiều lần đăng nhập. Vui lòng thử lại sau.", 429)

    admin = (
        Admin.query.filter(
            (Admin.email == identifier)
            | (Admin.admin_id == identifier)
            | (Admin.admin_code == identifier),
            Admin.deleted_at.is_(None),
        ).first()
    )

    if not admin or not verify_password(password, admin.password):
        if _rate_limited("login", identifier, 10, 900):
            return error_response("RATE_LIMITED", "Quá nhiều lần đăng nhập. Vui lòng thử lại sau.", 429)
        return error_response(
            "INVALID_CREDENTIALS",
            "Email hoặc mật khẩu không chính xác.",
            401,
        )

    _clear_login_limit(identifier)

    if not admin.password.startswith("pbkdf2_sha256$"):
        admin.password = hash_password(password)
        db.session.commit()

    access_token = create_jwt_token(
        admin_id=admin.admin_id,
        email=admin.email,
        role=admin.role,
        token_type="access",
    )
    refresh_token = create_jwt_token(
        admin_id=admin.admin_id,
        email=admin.email,
        role=admin.role,
        token_type="refresh",
    )

    return (
        jsonify(
            {
                "access_token": access_token,
                "refresh_token": refresh_token,
                "token_type": "Bearer",
                "expires_in": ACCESS_TOKEN_EXPIRES,
                "admin": {
                    "admin_id": admin.admin_id,
                    "uuid": admin.uuid,
                    "email": admin.email,
                    "full_name": admin.full_name,
                    "role": admin.role,
                    "is_first_login": admin.is_first_login,
                },
            }
        ),
        200,
    )


@api_bp.route("/auth/password-reset/request", methods=["POST"])
def password_reset_request():
    data = request.get_json(silent=True)
    email = data.get("email", "").strip() if isinstance(data, dict) and isinstance(data.get("email"), str) else ""
    if EMAIL.fullmatch(email) is None:
        return error_response("VALIDATION_ERROR", "Email không hợp lệ.", 422)
    if _rate_limited("reset_request", email, 20, 3600):
        return error_response("RATE_LIMITED", "Quá nhiều yêu cầu. Vui lòng thử lại sau.", 429)
    smtp_config = _reset_smtp_config()
    if smtp_config is None:
        return error_response("EMAIL_NOT_CONFIGURED", "Máy chủ chưa cấu hình gửi email.", 503)

    response = (jsonify({"message": "Nếu email tồn tại, mã đặt lại mật khẩu đã được gửi."}), 200)
    admin = Admin.query.filter_by(email=email, deleted_at=None).first()
    if admin is None or admin.reset_token and admin.expire_at and admin.expire_at > int(time.time() * 1000):
        return response

    code = secrets.token_urlsafe(24)
    admin.reset_token = hashlib.sha256(code.encode("utf-8")).hexdigest()
    admin.expire_at = int(time.time() * 1000) + 120_000
    db.session.commit()
    try:
        _send_reset_email(email, code, smtp_config)
    except (OSError, smtplib.SMTPException):
        admin.reset_token = None
        admin.expire_at = None
        db.session.commit()
        return error_response("EMAIL_SEND_FAILED", "Không gửi được email. Vui lòng thử lại.", 503)
    return response


@api_bp.route("/auth/password-reset/verify", methods=["POST"])
def password_reset_verify():
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return error_response("INVALID_JSON", "Dữ liệu không hợp lệ.", 400)
    email, code = data.get("email"), data.get("code")
    if not isinstance(email, str) or not isinstance(code, str):
        return error_response("VALIDATION_ERROR", "Email hoặc mã không hợp lệ.", 422)
    if _rate_limited("reset_verify", email, 10, 900):
        return error_response("RATE_LIMITED", "Quá nhiều lần thử mã. Vui lòng thử lại sau.", 429)
    admin = Admin.query.filter_by(email=email.strip(), deleted_at=None).first()
    if not _valid_reset_token(admin, code.strip()):
        return error_response("INVALID_RESET_CODE", "Mã không hợp lệ hoặc đã hết hạn.", 400)
    return jsonify({"valid": True}), 200


@api_bp.route("/auth/password-reset/confirm", methods=["POST"])
def password_reset_confirm():
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return error_response("INVALID_JSON", "Dữ liệu không hợp lệ.", 400)
    email, code, password = data.get("email"), data.get("code"), data.get("password")
    if not isinstance(email, str) or not isinstance(code, str) or not isinstance(password, str) or len(password) < 6:
        return error_response("VALIDATION_ERROR", "Email, mã hoặc mật khẩu không hợp lệ.", 422)
    if _rate_limited("reset_confirm", email, 10, 900):
        return error_response("RATE_LIMITED", "Quá nhiều lần thử mã. Vui lòng thử lại sau.", 429)
    admin = Admin.query.filter_by(email=email.strip(), deleted_at=None).first()
    if not _valid_reset_token(admin, code.strip()):
        return error_response("INVALID_RESET_CODE", "Mã không hợp lệ hoặc đã hết hạn.", 400)
    admin.password = hash_password(password)
    admin.reset_token = None
    admin.expire_at = None
    db.session.commit()
    return jsonify({"message": "Đặt lại mật khẩu thành công."}), 200


@api_bp.route("/auth/refresh", methods=["POST"])
def auth_refresh():
    token = extract_bearer_token()
    if not token:
        body = request.get_json(silent=True)
        if isinstance(body, dict):
            token = body.get("refresh_token")

    if not token:
        return error_response(
            "MISSING_TOKEN",
            "Thiếu token xác thực trong header Authorization (Bearer <token>).",
            401,
        )

    try:
        payload = decode_jwt_token(token, expected_type="refresh")
    except ValueError as exc:
        return error_response("INVALID_TOKEN", str(exc), 401)

    admin = Admin.query.filter_by(admin_id=payload.get("sub"), deleted_at=None).first()
    if admin is None:
        return error_response("INVALID_TOKEN", "Tài khoản không còn hoạt động.", 401)

    new_access_token = create_jwt_token(
        admin_id=admin.admin_id,
        email=admin.email,
        role=admin.role,
        token_type="access",
    )

    return (
        jsonify(
            {
                "access_token": new_access_token,
                "token_type": "Bearer",
                "expires_in": ACCESS_TOKEN_EXPIRES,
            }
        ),
        200,
    )


@api_bp.route("/auth/me", methods=["GET"])
def auth_me():
    token = extract_bearer_token()
    if not token:
        return error_response(
            "MISSING_TOKEN",
            "Thiếu token xác thực trong header Authorization (Bearer <token>).",
            401,
        )
    try:
        payload = decode_jwt_token(token, expected_type="access")
    except ValueError as exc:
        return error_response("INVALID_TOKEN", str(exc), 401)

    admin_id = payload.get("sub")
    admin = Admin.query.filter_by(admin_id=admin_id, deleted_at=None).first()
    if not admin:
        return error_response("ADMIN_NOT_FOUND", "Không tìm thấy tài khoản quản trị viên.", 404)

    return jsonify({"admin": admin.to_dict(include_password=False)}), 200


@api_bp.route("/students", methods=["GET"])
@require_sync_access
def list_students():
    limit = max(1, min(request.args.get("limit", 100, type=int), 500))
    offset = max(0, request.args.get("offset", 0, type=int))
    if g.current_admin.role == "SUPER_ADMIN":
        query = Student.query.filter_by(deleted_at=None)
    else:
        query = SyncRepository.scoped_query(Student, g.current_admin.admin_id).filter(Student.deleted_at.is_(None))
    total = query.count()
    items = [student.to_dict() for student in query.offset(offset).limit(limit).all()]
    return jsonify({"items": items, "total": total, "limit": limit, "offset": offset,
                    "count": len(items), "students": items}), 200


def _face_subject(subject_id):
    admin = g.current_admin
    if admin.role not in ("SUPER_ADMIN", "ADMIN"):
        return None, error_response("FORBIDDEN", "Tài khoản không có quyền.", 403)
    if not subject_id:
        if admin.role == "SUPER_ADMIN":
            return None, None
        return None, error_response("FORBIDDEN", "Cần chọn môn học mình phụ trách.", 403)
    subject = Subject.query.filter_by(subject_id=subject_id, deleted_at=None).first()
    if subject is None:
        return None, error_response("SUBJECT_NOT_FOUND", "Không tìm thấy môn học.", 404)
    if admin.role != "SUPER_ADMIN" and subject.instructor_id != admin.admin_id:
        return None, error_response("FORBIDDEN", "Chỉ được thao tác trong môn mình phụ trách.", 403)
    return subject, None


def _face_fields(allow_json=False):
    if request.content_length is None:
        raise ValueError("Thiếu kích thước yêu cầu.")
    if request.content_length > MAX_UPLOAD_BYTES + 64 * 1024:
        raise InvalidFace("Yêu cầu tải ảnh vượt kích thước cho phép.")
    if request.mimetype == "multipart/form-data":
        return request.form
    if allow_json and request.is_json:
        data = request.get_json(silent=True)
        if isinstance(data, dict):
            return data
    raise ValueError("Định dạng yêu cầu không hợp lệ.")


def _face_field(fields, field, limit, required=False):
    value = fields.get(field, "")
    if value is None and not required:
        return ""
    if not isinstance(value, str):
        raise ValueError(f"Trường {field} phải là chuỗi.")
    value = value.strip()
    if len(value) > limit or "\x00" in value or (required and not value):
        raise ValueError(f"Trường {field} thiếu hoặc không hợp lệ.")
    return value


def _face_unavailable(exc):
    db.session.rollback()
    current_app.logger.warning("Face service unavailable: %s",
                               str(exc) if isinstance(exc, FaceUnavailable) else "schema migration required")
    return error_response("FACE_SERVICE_UNAVAILABLE", "Hệ thống nhận diện tạm thời không khả dụng.", 503)


@api_bp.route("/students", methods=["POST"])
@require_sync_access
def register_student():
    multipart = request.mimetype == "multipart/form-data"
    try:
        try:
            fields = _face_fields(allow_json=True)
        except InvalidFace:
            raise
        except ValueError as exc:
            return error_response("INVALID_REQUEST", str(exc), 400)
        student_id = _face_field(fields, "student_id", 255, required=True)
        full_name = _face_field(fields, "full_name", 255, required=True)
        email = _face_field(fields, "email", 255)
        phone = _face_field(fields, "phone", 50)
        subject_id = _face_field(fields, "subject_id", 255)
        password = _face_field(fields, "checkin_password", 128, required=multipart)
        if not valid_contact({"email": email, "phone": phone}):
            raise ValueError("Email hoặc số điện thoại không hợp lệ.")
        subject, error = _face_subject(subject_id)
        if error:
            return error
        if db.session.get(Student, student_id) is not None:
            return error_response("STUDENT_CONFLICT", "Mã sinh viên đã tồn tại.", 409)

        student = Student(student_id=student_id, full_name=full_name, email=email or None,
                          phone=phone or None, checkin_password=hash_checkin_password_if_needed(password) if password else None)
        face_512 = None
        if multipart:
            dimension = enrollment_dimension()
            model = get_model(dimension)
            photo = decode_image(request.files.get("photo"))
            embedding, face = model.extract(photo)
            student.photo_data = avatar_jpeg(face)
            if dimension == 192:
                student.face_embedding = embedding
            else:
                face_512 = StudentFace512(student_id=student_id, embedding=embedding, model_sha256=model.sha256,
                                          photo_sha256=hashlib.sha256(student.photo_data).hexdigest())
        db.session.add(student)
        db.session.flush()
        if subject:
            db.session.add(Enrollment(student_id=student_id, subject_id=subject.subject_id,
                                      enrollment_status="Enrolled"))
        if face_512 is not None:
            db.session.add(face_512)
        db.session.commit()
        return jsonify(student.to_dict()), 201
    except InvalidFace as exc:
        return error_response("INVALID_FACE_IMAGE", str(exc), 422)
    except FaceUnavailable as exc:
        return _face_unavailable(exc)
    except ValueError as exc:
        return error_response("VALIDATION_ERROR", str(exc), 422)
    except ProgrammingError as exc:
        if getattr(exc.orig, "pgcode", None) != "42P01":
            raise
        return _face_unavailable(exc)
    except IntegrityError:
        db.session.rollback()
        if db.session.get(Student, student_id) is not None:
            return error_response("STUDENT_CONFLICT", "Mã sinh viên đã tồn tại.", 409)
        raise


def _canonical_checkin_date(value):
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
        raise ValueError("Ngày điểm danh phải có định dạng YYYY-MM-DD.")
    return date.fromisoformat(value)


def _attendance_row_date(query, day):
    return query.filter(CheckinHistory.checkin_date.in_((day.isoformat(), day.strftime("%d/%m/%Y"))))


@api_bp.route("/attendance/face", methods=["POST"])
@require_sync_access
def checkin_face():
    try:
        fields = _face_fields()
        student_id = _face_field(fields, "student_id", 255, required=True)
        subject_id = _face_field(fields, "subject_id", 255, required=True)
        now = datetime.now(timezone(timedelta(hours=7)))
        day = _canonical_checkin_date(_face_field(fields, "checkin_date", 10) or now.date().isoformat())
        time = _face_field(fields, "checkin_time", 8) or now.strftime("%H:%M:%S")
        if not re.fullmatch(r"\d{2}:\d{2}:\d{2}", time):
            raise ValueError("Giờ điểm danh phải có định dạng HH:MM:SS.")
        clock_time.fromisoformat(time)
        raw_uuid = _face_field(fields, "uuid", 36)
        checkin_uuid = str(UUID(raw_uuid)) if raw_uuid else None
        _, error = _face_subject(subject_id)
        if error:
            return error
        # Serialize check-ins for the same student and keep the reference stable during verification.
        student = Student.query.filter_by(student_id=student_id, deleted_at=None).with_for_update().first()
        if student is None:
            return error_response("STUDENT_NOT_FOUND", "Không tìm thấy sinh viên.", 404)
        enrollment = Enrollment.query.filter_by(student_id=student_id, subject_id=subject_id,
                                                deleted_at=None).with_for_update().first()
        if enrollment is None or enrollment.enrollment_status != "Enrolled":
            return error_response("NOT_ENROLLED", "Sinh viên chưa ghi danh môn học.", 422)

        face_512 = db.session.get(StudentFace512, student_id)
        if face_512 is not None and (student.photo_deleted or not student.photo_data
                                    or hashlib.sha256(student.photo_data).hexdigest() != face_512.photo_sha256):
            if student.face_embedding is None:
                return error_response("FACE_REFERENCE_STALE", "Cần cập nhật lại khuôn mặt đã đăng ký.", 422)
            face_512 = None
        dimension = 512 if face_512 is not None else 192
        reference = face_512.embedding if face_512 is not None else student.face_embedding
        if reference is None:
            return error_response("FACE_NOT_ENROLLED", "Sinh viên chưa đăng ký khuôn mặt.", 422)
        model = get_model(dimension)
        if face_512 is not None and model.sha256 != face_512.model_sha256:
            raise FaceUnavailable("Configured 512 model differs from the enrollment model")
        probe, _ = model.extract(decode_image(request.files.get("image")))
        if not matches(probe, reference, dimension):
            return error_response("FACE_MISMATCH", "Khuôn mặt không khớp.", 422)

        owner = CheckinHistory.query.filter_by(student_id=student_id, subject_id=subject_id, deleted_at=None)
        same_day = _attendance_row_date(owner, day)
        if checkin_uuid and CheckinHistory.query.filter_by(uuid=checkin_uuid).first() is not None:
            if same_day.filter_by(uuid=checkin_uuid).first() is None:
                return error_response("CHECKIN_UUID_CONFLICT", "UUID điểm danh đã được sử dụng.", 409)
        existing = same_day.order_by(CheckinHistory.checkin_id).first()
        status = 200
        if existing is None:
            existing = CheckinHistory(student_id=student_id, subject_id=subject_id,
                                      checkin_date=day.isoformat(), checkin_time=time)
            if checkin_uuid:
                existing.uuid = checkin_uuid
            db.session.add(existing)
            db.session.commit()
            status = 201
        return jsonify(matched=True, student_id=student_id, student_name=student.full_name,
                       message="Điểm danh thành công", uuid=existing.uuid), status
    except InvalidFace as exc:
        return error_response("INVALID_FACE_IMAGE", str(exc), 422)
    except FaceUnavailable as exc:
        return _face_unavailable(exc)
    except ValueError as exc:
        return error_response("VALIDATION_ERROR", str(exc), 400)
    except ProgrammingError as exc:
        if getattr(exc.orig, "pgcode", None) != "42P01":
            raise
        return _face_unavailable(exc)
    except IntegrityError:
        db.session.rollback()
        return error_response("CHECKIN_CONFLICT", "Bản ghi điểm danh bị xung đột.", 409)


@api_bp.route("/attendance/face", methods=["GET"])
@require_sync_access
def list_face_checkins():
    subject_id = request.args.get("subject_id", "").strip()
    query = CheckinHistory.query.filter_by(deleted_at=None)
    if subject_id:
        _, error = _face_subject(subject_id)
        if error:
            return error
        query = query.filter_by(subject_id=subject_id)
    elif g.current_admin.role != "SUPER_ADMIN":
        query = SyncRepository.scoped_query(CheckinHistory, g.current_admin.admin_id).filter_by(deleted_at=None)
    if request.args.get("date"):
        try:
            query = _attendance_row_date(query, _canonical_checkin_date(request.args["date"]))
        except ValueError as exc:
            return error_response("VALIDATION_ERROR", str(exc), 400)
    limit = max(1, min(request.args.get("limit", 100, type=int), 500))
    offset = max(0, request.args.get("offset", 0, type=int))
    records = query.order_by(CheckinHistory.checkin_id.desc()).offset(offset).limit(limit).all()
    return jsonify(items=[row.to_dict() for row in records], limit=limit, offset=offset)


@api_bp.route("/subjects", methods=["GET"])
@require_sync_access
def list_subjects():
    instructor_id = request.args.get("instructor_id")
    limit = max(1, min(request.args.get("limit", 100, type=int), 500))
    offset = max(0, request.args.get("offset", 0, type=int))
    if g.current_admin.role != "SUPER_ADMIN":
        if instructor_id and instructor_id != g.current_admin.admin_id:
            return error_response("FORBIDDEN", "Chỉ được xem môn mình phụ trách.", 403)
        query = Subject.query.filter_by(instructor_id=g.current_admin.admin_id, deleted_at=None)
    elif instructor_id:
        query = Subject.query.filter_by(instructor_id=instructor_id, deleted_at=None)
    else:
        query = Subject.query.filter_by(deleted_at=None)
    total = query.count()
    items = [subject.to_dict() for subject in query.offset(offset).limit(limit).all()]
    return jsonify({"items": items, "total": total, "limit": limit, "offset": offset,
                    "count": len(items), "subjects": items}), 200


@api_bp.route("/admins", methods=["GET"])
@require_sync_access
def list_admins():
    limit = max(1, min(request.args.get("limit", 100, type=int), 500))
    offset = max(0, request.args.get("offset", 0, type=int))
    query = SyncRepository.scoped_query(
        Admin,
        None if g.current_admin.role == "SUPER_ADMIN" else g.current_admin.admin_id,
    )
    query = query.filter(Admin.deleted_at.is_(None))
    total = query.count()
    items = [admin.to_dict(include_password=False) for admin in query.offset(offset).limit(limit).all()]
    return jsonify({"items": items, "total": total, "limit": limit, "offset": offset,
                    "count": len(items), "admins": items}), 200


@api_bp.route("/import/csv", methods=["POST"])
@require_sync_access
def import_csv():
    if "file" not in request.files:
        return error_response(
            "MISSING_FILE",
            "Thiếu tệp CSV tải lên (trường 'file' trong multipart/form-data là bắt buộc).",
            400,
        )

    uploaded_file = request.files["file"]
    if not uploaded_file or not uploaded_file.filename:
        return error_response(
            "EMPTY_FILENAME",
            "Tên tệp tải lên không hợp lệ hoặc trống.",
            400,
        )

    raw_bytes = uploaded_file.read()
    if not raw_bytes or not raw_bytes.strip():
        return error_response(
            "EMPTY_FILE",
            "Tệp CSV tải lên rỗng.",
            400,
        )

    try:
        csv_content = raw_bytes.decode("utf-8-sig")
    except UnicodeDecodeError:
        csv_content = raw_bytes.decode("latin-1")

    import_type = request.form.get("type") or request.args.get("type")
    subject_id = request.form.get("subject_id") or request.args.get("subject_id")
    resolved_type = resolve_csv_import_type(csv_content, import_type)
    if g.current_admin.role != "SUPER_ADMIN":
        if resolved_type not in {"student", "students"}:
            return error_response("FORBIDDEN", "Admin chỉ được import sinh viên của môn mình phụ trách.", 403)
        assigned = {row.subject_id for row in Subject.query.filter_by(
            instructor_id=g.current_admin.admin_id, deleted_at=None
        ).all()}
        reader = csv.DictReader(io.StringIO(csv_content.strip()))
        for row in reader:
            if not any(row.values()):
                continue
            row_subject_id = row.get("subject_id") or subject_id
            if row_subject_id not in assigned:
                return error_response("FORBIDDEN", "CSV chứa sinh viên ngoài môn được phân công.", 403)

    conn = _get_redis_conn()
    queue = Queue("default", connection=conn)
    job = queue.enqueue(
        process_csv_import,
        csv_content,
        import_type,
        subject_id,
        job_timeout=300,
        result_ttl=86400,
    )
    job.meta["owner_admin_id"] = g.current_admin.admin_id
    job.save_meta()

    return (
        jsonify(
            {
                "job_id": job.id,
                "status": "queued",
                "message": "Đã nhận file CSV và đưa vào hàng đợi xử lý.",
            }
        ),
        202,
    )


@api_bp.route("/jobs/<string:job_id>", methods=["GET"])
@require_sync_access
def get_job_status(job_id: str):
    conn = _get_redis_conn()
    try:
        job = Job.fetch(job_id, connection=conn)
    except NoSuchJobError:
        return error_response(
            "JOB_NOT_FOUND",
            f"Không tìm thấy tác vụ nền với id '{job_id}'.",
            404,
        )
    except Exception as exc:
        return error_response(
            "JOB_FETCH_ERROR",
            f"Không thể truy vấn trạng thái job: {str(exc)}",
            404,
        )

    if (g.current_admin.role != "SUPER_ADMIN"
            and job.meta.get("owner_admin_id") != g.current_admin.admin_id):
        return error_response("JOB_NOT_FOUND", "Không tìm thấy tác vụ nền.", 404)

    raw_status = job.get_status(refresh=True)
    status_str = raw_status.value if hasattr(raw_status, "value") else str(raw_status)

    return (
        jsonify(
            {
                "job_id": job.id,
                "status": status_str,
                "created_at": job.created_at.strftime("%Y-%m-%dT%H:%M:%SZ") if job.created_at else None,
                "ended_at": job.ended_at.strftime("%Y-%m-%dT%H:%M:%SZ") if job.ended_at else None,
                "result": job.result if status_str == "finished" else None,
                "error": job.exc_info if status_str == "failed" else None,
            }
        ),
        200,
    )


@api_bp.route("/sync/push", methods=["POST"])
@require_sync_access
def sync_push():
    payload = request.get_json(silent=True)
    if not isinstance(payload, dict):
        return error_response(
            "INVALID_JSON",
            "Body request phải là một JSON object chứa dữ liệu đồng bộ.",
            400,
        )

    if g.current_admin.role != "SUPER_ADMIN":
        changes = payload.get("changes", payload)
        if isinstance(changes, list):
            admin_changes = [change for change in changes if isinstance(change, dict)
                             and str(change.get("table_name", "")).lower() in {"admin", "admins"}]
        elif isinstance(changes, dict):
            admin_changes = changes.get("admin", [])
        else:
            admin_changes = []
        for change in admin_changes:
            if not isinstance(change, dict):
                return error_response("FORBIDDEN", "Không có quyền thay đổi tài khoản.", 403)
            operation = str(change.get("operation", "UPDATE")).upper()
            record = change.get("payload", {}) if isinstance(changes, list) else change
            target_uuid = change.get("uuid") if isinstance(changes, list) else record.get("uuid")
            uuid_owner = Admin.query.filter_by(uuid=target_uuid).first() if target_uuid else None
            if (operation == "DELETE" or not isinstance(record, dict)
                    or record.get("admin_id") != g.current_admin.admin_id
                    or record.get("role", g.current_admin.role) != g.current_admin.role
                    or record.get("deleted_at") is not None
                    or (uuid_owner is not None and uuid_owner.admin_id != g.current_admin.admin_id)):
                return error_response("FORBIDDEN", "Admin chỉ được đồng bộ hồ sơ của chính mình.", 403)

        if isinstance(changes, list):
            subject_changes = [change for change in changes if isinstance(change, dict)
                               and str(change.get("table_name", "")).lower() in {"subject", "subjects"}]
        elif isinstance(changes, dict):
            subject_changes = changes.get("subjects", [])
        else:
            subject_changes = []
        for change in subject_changes:
            if not isinstance(change, dict):
                return error_response("FORBIDDEN", "Không có quyền thay đổi môn học.", 403)
            operation = str(change.get("operation", "UPDATE")).upper()
            record = change.get("payload", {}) if isinstance(changes, list) else change
            if not isinstance(record, dict):
                return error_response("FORBIDDEN", "Không có quyền thay đổi môn học.", 403)
            target_uuid = change.get("uuid") if isinstance(changes, list) else record.get("uuid")
            existing = Subject.query.filter_by(uuid=target_uuid).first() if target_uuid else None
            if existing is None and record.get("subject_id"):
                existing = Subject.query.filter_by(subject_id=record["subject_id"]).first()
            if ((existing is not None and existing.instructor_id != g.current_admin.admin_id)
                    or (operation != "DELETE" and record.get("instructor_id") != g.current_admin.admin_id)):
                return error_response("FORBIDDEN", "Admin chỉ được sửa môn mình phụ trách.", 403)

        requested = list(_sync_change_rows(payload))
        assigned = {row.subject_id for row in Subject.query.filter_by(
            instructor_id=g.current_admin.admin_id, deleted_at=None
        ).all()}
        assigned.update(record.get("subject_id") for table, operation, record, _ in requested
                        if table == "subjects" and operation != "DELETE"
                        and record.get("instructor_id") == g.current_admin.admin_id)
        pending_students = {record.get("student_id") for table, operation, record, _ in requested
                            if table == "enrollments" and operation != "DELETE"
                            and record.get("subject_id") in assigned}
        scoped_models = {
            "students": Student,
            "enrollments": Enrollment,
            "checkin_history": CheckinHistory,
            "email_recipients": EmailRecipient,
        }
        for table, operation, record, record_uuid in requested:
            model = scoped_models.get(table)
            if model is None:
                continue
            existing = model.query.filter_by(uuid=record_uuid).first() if record_uuid else None
            if table == "students":
                student_id = record.get("student_id") or getattr(existing, "student_id", None)
                if (not student_id or (existing and record.get("student_id")
                                       and record["student_id"] != existing.student_id)):
                    return error_response("FORBIDDEN", "Không có quyền sửa sinh viên này.", 403)
                has_assigned_enrollment = Enrollment.query.filter(
                    Enrollment.student_id == student_id,
                    Enrollment.subject_id.in_(assigned),
                    Enrollment.deleted_at.is_(None),
                ).first() is not None
                if not has_assigned_enrollment and student_id not in pending_students:
                    return error_response("FORBIDDEN", "Sinh viên không thuộc môn được phân công.", 403)
                if operation == "DELETE" and Enrollment.query.filter(
                    Enrollment.student_id == student_id,
                    Enrollment.subject_id.notin_(assigned),
                    Enrollment.deleted_at.is_(None),
                ).first() is not None:
                    return error_response("FORBIDDEN", "Sinh viên còn thuộc môn của giảng viên khác.", 403)
            else:
                subject_id = record.get("subject_id") or getattr(existing, "subject_id", None)
                if (subject_id not in assigned or (existing is not None
                        and existing.subject_id not in assigned)):
                    return error_response("FORBIDDEN", "Bản ghi ngoài môn được phân công.", 403)
                if existing is not None and record.get("subject_id") not in (None, existing.subject_id):
                    return error_response("FORBIDDEN", "Không được chuyển bản ghi sang môn khác.", 403)

    try:
        result = SyncRepository.push_changes(payload)
        return jsonify(result), 200
    except IntegrityError as exc:
        db.session.rollback()
        orig_msg = str(getattr(exc, "orig", exc))
        return error_response(
            "INTEGRITY_CONFLICT",
            "Vi phạm ràng buộc khóa ngoại (Foreign Key) hoặc tính duy nhất (Unique) khi đồng bộ.",
            409,
            details={"db_error": orig_msg},
        )
    except (ValueError, DataError) as exc:
        db.session.rollback()
        return error_response(
            "VALIDATION_ERROR",
            str(exc),
            422,
        )


@api_bp.route("/sync/pull", methods=["GET", "POST"])
@require_sync_access
def sync_pull():
    is_android_since_seq = "since_seq" in request.args
    if request.method == "POST":
        body = request.get_json(silent=True)
        if body is None:
            if request.is_json:
                return error_response("INVALID_JSON", "Body request phải là JSON object.", 400)
            body = {}
        if not isinstance(body, dict):
            return error_response("INVALID_JSON", "Body request phải là JSON object.", 400)
        if "since_seq" in body:
            is_android_since_seq = True
        raw_after_seq = body.get(
            "after_seq",
            body.get("since_seq", request.args.get("after_seq", request.args.get("since_seq", 0))),
        )
        raw_limit = body.get("limit", request.args.get("limit", 100))
    else:
        raw_after_seq = request.args.get("after_seq", request.args.get("since_seq", 0))
        raw_limit = request.args.get("limit", 100)

    try:
        after_seq = int(raw_after_seq)
        limit = int(raw_limit)
    except (TypeError, ValueError):
        return error_response(
            "INVALID_PARAMS",
            "Tham số 'after_seq' (hoặc 'since_seq') và 'limit' phải là số nguyên.",
            400,
        )

    if after_seq < 0 or limit <= 0:
        return error_response(
            "INVALID_PARAMS",
            "Tham số 'after_seq' phải >= 0 và 'limit' phải > 0.",
            400,
        )

    flat_mode = is_android_since_seq or request.args.get("format") == "flat"
    result = SyncRepository.pull_all_changes(
        after_seq=after_seq,
        limit=limit,
        flat_changes=flat_mode,
        admin_id=None if g.current_admin.role == "SUPER_ADMIN" else g.current_admin.admin_id,
    )
    return jsonify(result), 200


@api_bp.route("/sync/status", methods=["GET"])
@require_sync_access
def sync_status():
    if g.current_admin.role == "SUPER_ADMIN":
        scope_signature = "super-admin"
    else:
        subject_ids = sorted(row.subject_id for row in Subject.query.filter_by(
            instructor_id=g.current_admin.admin_id, deleted_at=None
        ).all())
        scope_signature = hashlib.sha256("\n".join(subject_ids).encode("utf-8")).hexdigest()
    return (
        jsonify(
            {
                "status": "ok",
                "scope_signature": scope_signature,
                "student_face_sync_version": 1,
                "student_photo_sync_version": 1,
                "latest_seq": SyncRepository.get_latest_seq(
                    None if g.current_admin.role == "SUPER_ADMIN" else g.current_admin.admin_id
                ),
            }
        ),
        200,
    )




def report_access(view):
    @wraps(view)
    def wrapped(subject_id, **kwargs):
        if g.current_admin.role != "SUPER_ADMIN":
            return error_response("FORBIDDEN", "Chỉ Super Admin được quản lý báo cáo email.", 403)
        if not Subject.query.filter_by(subject_id=subject_id, deleted_at=None).first():
            return error_response("SUBJECT_NOT_FOUND", "Không tìm thấy môn học.", 404)
        return view(subject_id, **kwargs)
    return require_sync_access(wrapped)


@api_bp.route("/subjects/<subject_id>/email-recipients", methods=["GET", "POST"])
@api_bp.route("/subjects/<subject_id>/email-recipients/<int:email_id>", methods=["PUT", "DELETE"])
@report_access
def report_recipients(subject_id, email_id=None):
    query = EmailRecipient.query.filter_by(subject_id=subject_id)
    active = query.filter_by(deleted_at=None)
    if request.method == "GET":
        try:
            limit = int(request.args.get("limit", 100))
            offset = int(request.args.get("offset", 0))
            if not 1 <= limit <= 500 or offset < 0:
                raise ValueError
        except ValueError:
            return error_response("VALIDATION_ERROR", "Phân trang không hợp lệ.", 422)
        rows = active.order_by(EmailRecipient.email_id).offset(offset).limit(limit)
        return jsonify(items=[row.to_dict() for row in rows], total=active.count(),
                       limit=limit, offset=offset)

    if email_id is not None:
        row = active.filter_by(email_id=email_id).first()
        if not row:
            return error_response("EMAIL_RECIPIENT_NOT_FOUND", "Không tìm thấy người nhận.", 404)
        if request.method == "DELETE":
            row.deleted_at = datetime.now(timezone.utc)
            db.session.commit()
            return "", 204

    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return error_response("INVALID_JSON", "Cần đối tượng JSON.", 400)
    creating = request.method == "POST"
    fields = {"recipient_name", "email_address", "is_selected"}
    if creating:
        fields.add("added_date")
    name = data.get("recipient_name")
    added = data.get("added_date")
    address = data.get("email_address", "" if creating else row.email_address)
    if (not data or data.keys() - fields or not isinstance(address, str)
            or not EMAIL.fullmatch(address.strip()) or len(address.strip()) > 255
            or (name is not None and (not isinstance(name, str) or len(name) > 255))
            or (added is not None and (not isinstance(added, str) or len(added) > 50))
            or not isinstance(data.get("is_selected", True), bool)):
        return error_response("VALIDATION_ERROR", "Dữ liệu người nhận không hợp lệ.", 422)
    address = address.strip().lower()
    duplicate = query.filter(db.func.lower(EmailRecipient.email_address) == address).first()
    if duplicate and duplicate.email_id != email_id and (not creating or not duplicate.deleted_at):
        return error_response("EMAIL_RECIPIENT_CONFLICT", "Email đã tồn tại.", 409)
    if creating:
        row = duplicate or EmailRecipient(subject_id=subject_id)
        row.deleted_at = None
        row.added_date = added or date.today().isoformat()
        row.recipient_name = name
        row.is_selected = data.get("is_selected", True)
        db.session.add(row)
    if "recipient_name" in data:
        row.recipient_name = name
    if "is_selected" in data:
        row.is_selected = data["is_selected"]
    row.email_address = address
    try:
        db.session.commit()
    except IntegrityError:
        db.session.rollback()
        return error_response("EMAIL_RECIPIENT_CONFLICT", "Email đã tồn tại.", 409)
    return jsonify(row.to_dict()), 201 if creating else 200


@api_bp.post("/subjects/<subject_id>/send-report")
@report_access
def queue_subject_report(subject_id):
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return error_response("INVALID_JSON", "Cần đối tượng JSON.", 400)
    try:
        start, end = [(_canonical_checkin_date(data[key]).isoformat() if key in data else None)
                      for key in ("date_from", "date_to")]
        if (start and end and start > end) or data.keys() - {"date_from", "date_to", "expected_recipients"}:
            raise ValueError
    except (TypeError, ValueError):
        return error_response("VALIDATION_ERROR", "Khoảng ngày không hợp lệ.", 422)
    addresses = selected_addresses(subject_id)
    # An older client may omit this guard. Never send to addresses supplied by the client.
    if "expected_recipients" in data:
        expected = data["expected_recipients"]
        if (not isinstance(expected, list) or len(expected) > 20
                or not all(isinstance(item, str) for item in expected)):
            return error_response("VALIDATION_ERROR", "Danh sách không hợp lệ.", 422)
        if sorted(item.strip().lower() for item in expected) != sorted(item.lower() for item in addresses):
            return error_response("RECIPIENTS_CHANGED", "Danh sách người nhận đã thay đổi.", 409)
    if not addresses:
        return error_response("NO_RECIPIENTS", "Chưa chọn người nhận.", 409)
    if len(addresses) > 20:
        return error_response("VALIDATION_ERROR", "Chọn từ 1 đến 20 người nhận.", 422)
    if not _reset_smtp_config():
        return error_response("EMAIL_NOT_CONFIGURED", "Máy chủ chưa cấu hình gửi email.", 503)
    actor = g.current_admin.admin_id
    try:
        job = Queue("default", connection=_get_redis_conn()).enqueue(
            deliver_report, actor, subject_id, start, end, addresses, meta={"owner_admin_id": actor})
    except redis.RedisError:
        return error_response("QUEUE_UNAVAILABLE", "Không thể xếp hàng gửi báo cáo.", 503)
    return jsonify(job_id=job.id, status="queued", message="Đã tiếp nhận báo cáo."), 202
