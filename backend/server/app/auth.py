import base64
import hashlib
import hmac
import json
import os
import re
import time
from functools import wraps
from flask import current_app, request, jsonify

ACCESS_TOKEN_EXPIRES = 3600          # 1 giờ
REFRESH_TOKEN_EXPIRES = 7 * 86400    # 7 ngày


def _b64url_encode(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _b64url_decode(segment: str) -> bytes:
    padding = "=" * (-len(segment) % 4)
    return base64.urlsafe_b64decode((segment + padding).encode("ascii"))


def _get_secret() -> bytes:
    secret = current_app.config.get("SECRET_KEY")
    if not secret:
        raise RuntimeError("SECRET_KEY must be set")
    return secret.encode("utf-8")


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    rounds = 210_000
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, rounds)
    return f"pbkdf2_sha256${rounds}${base64.b64encode(salt).decode()}${base64.b64encode(digest).decode()}"


def is_sync_checkin_hash(value: object) -> bool:
    if not isinstance(value, str):
        return False
    legacy = re.fullmatch(
        r"pbkdf2_sha256\$([0-9]{6,7})\$[A-Za-z0-9+/]{21}[AQgw]==\$[A-Za-z0-9+/]{42}[AEIMQUYcgkosw048]=",
        value,
    )
    if legacy:
        return 100_000 <= int(legacy[1]) <= 1_000_000
    current = re.fullmatch(r"\$checkin\$1\$([0-9]{6,7})\$[0-9a-fA-F]{32}\$[0-9a-fA-F]{64}", value)
    return current is not None and 600_000 <= int(current[1]) <= 1_200_000


def verify_password(plain_password: str, stored_hash: str) -> bool:
    if not plain_password or not stored_hash:
        return False
    if stored_hash.startswith("pbkdf2_sha256$"):
        try:
            _, rounds_text, salt_text, hash_text = stored_hash.split("$")
            rounds = int(rounds_text)
            if not 100_000 <= rounds <= 1_000_000:
                return False
            salt = base64.b64decode(salt_text, validate=True)
            expected = base64.b64decode(hash_text, validate=True)
            if len(salt) != 16 or len(expected) != 32:
                return False
            actual = hashlib.pbkdf2_hmac("sha256", plain_password.encode("utf-8"), salt, rounds)
            return hmac.compare_digest(actual, expected)
        except (ValueError, TypeError):
            return False
    if len(stored_hash) == 64:
        return hmac.compare_digest(hashlib.sha256(plain_password.encode("utf-8")).hexdigest(),
                                   stored_hash.lower())
    return False


def create_jwt_token(admin_id: str, email: str, role: str, token_type: str = "access", expires_in: int = None,
                     credential_stamp: str = None, principal_type: str = None) -> str:
    if expires_in is None:
        expires_in = ACCESS_TOKEN_EXPIRES if token_type == "access" else REFRESH_TOKEN_EXPIRES

    now = int(time.time())
    header = {"alg": "HS256", "typ": "JWT"}
    payload = {
        "sub": admin_id,
        "email": email,
        "role": role,
        "type": token_type,
        "iat": now,
        "exp": now + expires_in,
    }
    if credential_stamp is not None:
        payload["auth_stamp"] = credential_stamp
    if principal_type is not None:
        payload["principal_type"] = principal_type

    header_b64 = _b64url_encode(json.dumps(header, separators=(",", ":")).encode("utf-8"))
    payload_b64 = _b64url_encode(json.dumps(payload, separators=(",", ":")).encode("utf-8"))
    signing_input = f"{header_b64}.{payload_b64}".encode("ascii")
    signature = hmac.new(_get_secret(), signing_input, hashlib.sha256).digest()
    sig_b64 = _b64url_encode(signature)
    return f"{header_b64}.{payload_b64}.{sig_b64}"


def _credential_stamp(admin) -> str:
    # Bind sessions to the current credential and principal without exposing its
    # password hash or adding a second database to track revocation.
    fields = [admin.admin_id, admin.uuid, admin.email, admin.role, admin.password]
    # Preserve existing sessions for the initial additive migration only.
    if getattr(admin, "auth_version", 0):
        fields.append(admin.auth_version)
    identity = json.dumps(fields,
                          separators=(",", ":")).encode("utf-8")
    return hmac.new(_get_secret(), identity, hashlib.sha256).hexdigest()


def create_admin_token(admin, token_type="access") -> str:
    return create_jwt_token(admin.admin_id, admin.email, admin.role, token_type=token_type,
                            credential_stamp=_credential_stamp(admin), principal_type="admin")


def valid_admin_session(payload, admin) -> bool:
    stamp = payload.get("auth_stamp")
    return (admin is not None and admin.deleted_at is None
            and getattr(admin, "is_active", True)
            and admin.role in {"ADMIN", "SUPER_ADMIN"}
            and payload.get("principal_type") in {None, "admin"}
            and payload.get("sub") == admin.admin_id and payload.get("role") == admin.role
            and isinstance(stamp, str) and hmac.compare_digest(stamp, _credential_stamp(admin)))


def _student_credential_stamp(account) -> str:
    identity = json.dumps(["student", account.account_id, account.student_id,
                           account.student.uuid, account.email, account.password],
                          separators=(",", ":")).encode("utf-8")
    return hmac.new(_get_secret(), identity, hashlib.sha256).hexdigest()


def create_student_token(account, token_type="access") -> str:
    return create_jwt_token(account.account_id, account.email, "STUDENT", token_type=token_type,
                            credential_stamp=_student_credential_stamp(account), principal_type="student")


def valid_student_session(payload, account) -> bool:
    stamp = payload.get("auth_stamp")
    return (account is not None and account.deleted_at is None
            and account.student is not None and account.student.deleted_at is None
            and payload.get("principal_type") == "student" and payload.get("role") == "STUDENT"
            and payload.get("sub") == account.account_id
            and isinstance(stamp, str) and hmac.compare_digest(stamp, _student_credential_stamp(account)))


def decode_jwt_token(token: str, expected_type: str = None) -> dict:
    if not token or not isinstance(token, str):
        raise ValueError("Token trống hoặc không hợp lệ.")

    parts = token.strip().split(".")
    if len(parts) != 3:
        raise ValueError("Định dạng JWT không hợp lệ.")

    header_b64, payload_b64, sig_b64 = parts
    signing_input = f"{header_b64}.{payload_b64}".encode("ascii")
    expected_sig = hmac.new(_get_secret(), signing_input, hashlib.sha256).digest()

    try:
        actual_sig = _b64url_decode(sig_b64)
        header = json.loads(_b64url_decode(header_b64).decode("utf-8"))
        payload = json.loads(_b64url_decode(payload_b64).decode("utf-8"))
    except Exception as exc:
        raise ValueError("Không thể giải mã JWT.") from exc

    if header.get("alg") != "HS256":
        raise ValueError("Thuật toán ký JWT không được hỗ trợ.")

    if not hmac.compare_digest(actual_sig, expected_sig):
        raise ValueError("Chữ ký JWT không hợp lệ.")

    now = int(time.time())
    exp = payload.get("exp")
    if exp is not None and int(exp) < now:
        raise ValueError("Token đã hết hạn.")

    if expected_type and payload.get("type") != expected_type:
        raise ValueError(f"Yêu cầu loại token '{expected_type}'.")

    return payload


def extract_bearer_token() -> str:
    auth_header = request.headers.get("Authorization", "").strip()
    if auth_header.lower().startswith("bearer "):
        return auth_header[7:].strip()
    return None


