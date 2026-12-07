import os
import sys
import time
import uuid
from pathlib import Path
from types import SimpleNamespace

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app import create_app, db
from app.auth import hash_password
from app.models import Admin
from app import routes


def test_server_password_reset_requires_email_code(monkeypatch):
    test_url = os.getenv("TEST_DATABASE_URL")
    if not test_url:
        pytest.skip("TEST_DATABASE_URL is required")
    monkeypatch.setenv("DATABASE_URL", test_url)
    monkeypatch.setenv("BREVO_SMTP_LOGIN", "test-login")
    monkeypatch.setenv("BREVO_SMTP_KEY", "test-key")
    monkeypatch.setenv("BREVO_SENDER_EMAIL", "sender@example.invalid")
    delivered = []
    monkeypatch.setattr(routes, "_send_reset_email",
                        lambda email, code, config: delivered.append((email, code)))
    app = create_app()
    suffix = uuid.uuid4().hex[:12]
    email = f"reset-{suffix}@example.invalid"
    with app.app_context():
        admin = Admin(admin_id=f"RESET_{suffix}", email=email, full_name="Reset Test",
                      password=hash_password("old-password"), role="ADMIN")
        db.session.add(admin)
        db.session.commit()
        try:
            client = app.test_client()
            reset_path = "/api/v1/auth/password-reset/"
            with monkeypatch.context() as missing_smtp:
                missing_smtp.delenv("BREVO_SMTP_KEY")
                response = client.post(reset_path + "request", json={"email": email})
                assert response.status_code == 503
                assert response.json["error"]["code"] == "EMAIL_NOT_CONFIGURED"

            def failing_sender(*args):
                raise OSError("SMTP unavailable")

            with monkeypatch.context() as failed_delivery:
                failed_delivery.setattr(routes, "_send_reset_email", failing_sender)
                response = client.post(reset_path + "request", json={"email": email})
                assert response.status_code == 503
                assert response.json["error"]["code"] == "EMAIL_SEND_FAILED"

            request = client.post(reset_path + "request", json={"email": email})
            assert request.status_code == 200
            assert len(delivered) == 1
            code = delivered[0][1]
            assert code not in request.get_data(as_text=True)
            invalid = client.post(reset_path + "verify", json={"email": email, "code": "000000"})
            assert invalid.status_code == 400
            assert invalid.json["error"]["code"] == "INVALID_RESET_CODE"
            with monkeypatch.context() as after_expiry:
                after_expiry.setattr(routes, "time", SimpleNamespace(time=lambda: time.time() + 121))
                for action in ("verify", "confirm"):
                    expired = client.post(reset_path + action,
                                          json={"email": email, "code": code, "password": "new-password"})
                    assert expired.status_code == 400
                    assert expired.json["error"]["code"] == "INVALID_RESET_CODE"
            assert client.post(reset_path + "verify",
                               json={"email": email, "code": code}).status_code == 200
            confirm = client.post(reset_path + "confirm",
                                  json={"email": email, "code": code, "password": "new-password"})
            assert confirm.status_code == 200
            assert client.post(reset_path + "confirm",
                               json={"email": email, "code": code,
                                     "password": "again-password"}).status_code == 400
            assert client.post("/api/v1/auth/login",
                               json={"email": email, "password": "old-password"}).status_code == 401
            assert client.post("/api/v1/auth/login",
                               json={"email": email, "password": "new-password"}).status_code == 200
        finally:
            db.session.rollback()
            Admin.query.filter_by(admin_id=admin.admin_id).delete()
            db.session.commit()
            db.session.remove()
