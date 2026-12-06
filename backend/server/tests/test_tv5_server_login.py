"""TV5: real auth/serialization units and optional PostgreSQL route integration.

No Android emulator or deployed server is represented by these tests.
"""
import base64
import hashlib
import os
import uuid
from datetime import datetime, timezone

import pytest

from app.auth import verify_password
from app.models import Admin
from app.repositories.sync_repository import _hash_password_if_needed


def android_format_hash(password):
    salt = bytes(range(16))  # Deterministic, test-only salt; production uses SecureRandom.
    digest = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 210_000)
    return "pbkdf2_sha256$210000$" + base64.b64encode(salt).decode() + "$" + base64.b64encode(digest).decode()


def test_android_pbkdf2_format_is_preserved_and_authenticates():
    encoded = android_format_hash("test-only-password")
    assert _hash_password_if_needed(encoded) == encoded
    assert verify_password("test-only-password", encoded)
    assert not verify_password("test-only-wrong", encoded)


def test_admin_default_serialization_never_contains_credentials():
    account = Admin(admin_id="TV5_UNIT", email="tv5@example.invalid", full_name="TV5",
                    role="ADMIN", password=android_format_hash("test-only-password"),
                    reset_token="test-only-reset-token")
    serialized = account.to_dict()
    assert "password" not in serialized
    assert "reset_token" not in serialized


@pytest.fixture
def isolated_backend(monkeypatch):
    test_url = os.getenv("TEST_DATABASE_URL")
    if not test_url:
        pytest.skip("Dedicated TEST_DATABASE_URL is not configured; no integration PASS")
    from sqlalchemy.engine import make_url
    if "test" not in (make_url(test_url).database or "").lower():
        pytest.fail("TV5 requires an explicitly named test database")
    from app import create_app, db
    from app import routes
    monkeypatch.setenv("DATABASE_URL", test_url)
    monkeypatch.setenv("SECRET_KEY", "tv5-test-only-signing-secret")
    # The tests exercise DB + routes; Redis throttling is outside their scope.
    monkeypatch.setattr(routes, "_rate_limited", lambda *args: False)
    monkeypatch.setattr(routes, "_clear_login_limit", lambda *args: None)
    app = create_app()
    app.config["TESTING"] = True
    suffix = uuid.uuid4().hex[:12]
    bootstrap_id = "TV5_BOOT_" + suffix
    target_id = "TV5_TARGET_" + suffix
    bootstrap_email = "tv5-boot-" + suffix + "@example.invalid"
    with app.app_context():
        bootstrap = Admin(admin_id=bootstrap_id, email=bootstrap_email, full_name="TV5 bootstrap",
                          role="SUPER_ADMIN", password=android_format_hash("test-only-bootstrap"))
        db.session.add(bootstrap)
        db.session.commit()
        try:
            client = app.test_client()
            response = client.post("/api/v1/auth/login", json={"email": bootstrap_email, "password": "test-only-bootstrap"})
            assert response.status_code == 200
            headers = {"Authorization": "Bearer " + response.json["access_token"]}
            yield client, headers, target_id, "tv5-target-" + suffix + "@example.invalid"
        finally:
            db.session.rollback()
            Admin.query.filter(Admin.admin_id.in_([bootstrap_id, target_id])).delete(synchronize_session=False)
            db.session.commit()
            db.session.remove()


@pytest.mark.parametrize("role", ["ADMIN", "SUPER_ADMIN"])
def test_push_then_login_me_and_password_change_without_password_pull(isolated_backend, role):
    client, headers, account_id, email = isolated_backend
    record_uuid = str(uuid.uuid4())
    timestamp = int(datetime.now(timezone.utc).timestamp() * 1000)

    def push_password(password, operation, delta):
        encoded = android_format_hash(password)
        payload = {"admin_id": account_id, "email": email, "full_name": "TV5 account", "role": role,
                   "uuid": record_uuid, "password": encoded}
        response = client.post("/api/v1/sync/push", headers=headers, json={
            "device_id": "tv5-test-device-a", "client_timestamp": timestamp + delta,
            "changes": [{"change_id": str(uuid.uuid4()), "uuid": record_uuid, "table_name": "admin",
                         "operation": operation, "updated_at": timestamp + delta, "payload": payload}]})
        assert response.status_code == 200
        assert not response.json.get("failed_change_ids")
        from app.models import Admin
        assert Admin.query.filter_by(admin_id=account_id).one().password == encoded

    def login(password):
        return client.post("/api/v1/auth/login", json={"email": email, "password": password})

    push_password("test-only-old", "INSERT", 0)
    signed_in = login("test-only-old")
    assert signed_in.status_code == 200
    user_headers = {"Authorization": "Bearer " + signed_in.json["access_token"]}
    me = client.get("/api/v1/auth/me", headers=user_headers)
    assert me.status_code == 200
    assert me.json["admin"]["role"] == role
    assert me.json["admin"]["admin_id"] == account_id
    assert "password" not in me.json["admin"]
    assert login("test-only-wrong").status_code == 401
    assert client.post("/api/v1/auth/login", json={"email": "missing-" + email, "password": "test-only-old"}).status_code == 401
    push_password("test-only-new", "UPDATE", 2000)
    assert login("test-only-old").status_code == 401
    renewed = login("test-only-new")
    assert renewed.status_code == 200
    assert client.get("/api/v1/auth/me", headers=user_headers).status_code == 401
    user_headers = {"Authorization": "Bearer " + renewed.json["access_token"]}
    pulled = client.get("/api/v1/sync/pull?format=flat&after_seq=0&limit=500", headers=user_headers)
    assert pulled.status_code == 200
    target = [c["payload"] for c in pulled.json["changes"] if c["table_name"] == "admin" and c["payload"]["admin_id"] == account_id]
    assert target
    assert all("password" not in row and "reset_token" not in row for row in target)
