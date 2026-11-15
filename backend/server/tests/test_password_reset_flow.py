import os
import sys
import uuid
from pathlib import Path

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
            request = client.post("/api/v1/auth/password-reset/request", json={"email": email})
            assert request.status_code == 200
            assert len(delivered) == 1
            code = delivered[0][1]
            assert client.post("/api/v1/auth/password-reset/verify",
                               json={"email": email, "code": "wrong"}).status_code == 400
            assert client.post("/api/v1/auth/password-reset/verify",
                               json={"email": email, "code": code}).status_code == 200
            confirm = client.post("/api/v1/auth/password-reset/confirm",
                                  json={"email": email, "code": code, "password": "new-password"})
            assert confirm.status_code == 200
            assert client.post("/api/v1/auth/password-reset/confirm",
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
