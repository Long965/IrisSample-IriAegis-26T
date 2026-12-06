"""Test bảo mật cơ bản cho xác thực và đồng bộ.

Test thường (không xfail) mà ĐỎ nghĩa là có lỗ hổng cần sửa.
Test xfail là điểm cần Lead xác nhận có phải thiết kế cố ý hay không.
"""
import base64
import hashlib
import hmac
import json
import time

import pytest

from sync_helpers import (auth_headers, creds, iso, latest_seq, login, new_uuid,
                          pull_all, push, rows)

pytestmark = pytest.mark.api

ATTACKER_KEY = "public-test-key-that-must-never-sign-tokens"


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _forge_token(admin: dict, secret: str, token_type: str = "refresh") -> str:
    now = int(time.time())
    header = _b64(json.dumps({"alg": "HS256", "typ": "JWT"}, separators=(",", ":")).encode())
    payload = _b64(json.dumps({"sub": admin["admin_id"], "email": admin["email"],
                               "role": admin.get("role", "ADMIN"), "type": token_type,
                               "iat": now, "exp": now + 600}, separators=(",", ":")).encode())
    sig = hmac.new(secret.encode(), f"{header}.{payload}".encode(), hashlib.sha256).digest()
    return f"{header}.{payload}.{_b64(sig)}"


@pytest.fixture(scope="module")
def session(api, v1):
    r = login(api, v1)
    if r.status_code != 200:
        pytest.skip("Chưa đăng nhập được: chạy `docker compose exec api python seed_admin.py` "
                    "hoặc đặt TEST_ADMIN_EMAIL / TEST_ADMIN_PASSWORD")
    return r.json()


# ---------- yêu cầu token ----------
@pytest.mark.parametrize("method,path", [("post", "/sync/push"), ("get", "/sync/pull"),
                                         ("post", "/import/csv"), ("get", "/jobs/khong-ton-tai")])
def test_data_endpoints_require_token(api, v1, method, path):
    """routes.py hiện không kiểm tra token ở các endpoint này. Bảng admin nằm trong đồng bộ,
    và import CSV (type=admin) nhận cả cột role, nên không cần đăng nhập vẫn tạo được SUPER_ADMIN."""
    kwargs = {"json": {}} if path == "/sync/push" else {}
    r = getattr(api, method)(f"{v1}{path}", timeout=10, **kwargs)
    assert r.status_code in (401, 403), f"HTTP {r.status_code}: endpoint đồng bộ không đòi token"


# ---------- JWT ----------
def test_forged_token_signed_with_public_key_is_rejected(api, v1, session):
    """A token signed with an attacker controlled public key must be rejected."""
    real = api.post(f"{v1}/auth/refresh",
                    headers={"Authorization": f"Bearer {session['refresh_token']}"}, timeout=10)
    assert real.status_code == 200, "điều kiện tiên quyết: refresh token thật phải dùng được"
    forged = _forge_token(session["admin"], ATTACKER_KEY)
    r = api.post(f"{v1}/auth/refresh", headers={"Authorization": f"Bearer {forged}"}, timeout=10)
    assert r.status_code == 401, "server accepted a token signed with a public key"


def test_access_token_cannot_be_used_to_refresh(api, v1, session):
    r = api.post(f"{v1}/auth/refresh",
                 headers={"Authorization": f"Bearer {session['access_token']}"}, timeout=10)
    assert r.status_code == 401


def test_login_rejects_stored_hash_as_password(api, v1, session):
    _, pw = creds()
    email, _ = creds()
    r = api.post(f"{v1}/auth/login",
                 json={"email": email, "password": hashlib.sha256(pw.encode()).hexdigest()},
                 timeout=10)
    assert r.status_code == 401


# ---------- dữ liệu nhạy cảm khi pull ----------
def test_pull_does_not_expose_reset_token(api, v1, session, db):
    hdr = auth_headers(api, v1)
    cursor = latest_seq(api, v1, hdr)
    aid = "ADM_T" + new_uuid()[:6].upper()
    secret = "RESET" + new_uuid()[:8]
    base = {"admin_id": aid, "email": f"{aid.lower()}@example.com", "full_name": "Test Admin",
            "uuid": new_uuid()}
    try:
        r = push(api, v1, hdr, {"admin": [{**base, "password": "x12345",
                                           "updated_at": iso(0)}]})
        assert r.status_code == 200
        # Reset credentials are server-owned and cannot be injected through sync.
        with db.cursor() as cursor_db:
            cursor_db.execute("UPDATE admin SET reset_token=%s WHERE admin_id=%s", (secret, aid))
        db.commit()
        recs, _ = pull_all(api, v1, hdr, cursor)
        found = rows(recs, "admin", admin_id=aid)
        assert found, "không kéo được tài khoản vừa tạo"
        assert all(rec.get("reset_token") != secret for rec in found)
    finally:  # dọn: xóa mềm tài khoản thử
        push(api, v1, hdr, {"admin": [{**base, "updated_at": iso(30), "deleted_at": iso(30)}]})
