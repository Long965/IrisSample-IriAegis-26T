import hashlib
import secrets
import time

import pytest


def test_reset_password_revokes_both_access_and_refresh(actors):
    from app import db
    from app.models import Admin
    code = secrets.token_urlsafe(24)
    account = Admin.query.filter_by(admin_id="teacher").first()
    account.reset_token = hashlib.sha256(code.encode()).hexdigest()
    account.expire_at = int(time.time() * 1000) + 120000
    db.session.commit()
    response = actors["client"].post("/api/v1/auth/password-reset/confirm", json={
        "email": account.email, "code": code, "password": secrets.token_urlsafe(18)})
    assert response.status_code == 200
    assert actors["client"].get("/api/v1/students", headers=actors["teacher"]).status_code == 401
    assert actors["client"].get("/api/v1/auth/me", headers=actors["teacher"]).status_code == 401
    assert actors["client"].post("/api/v1/auth/refresh", json={
        "refresh_token": actors["teacher_tokens"]["refresh_token"]}).status_code == 401


def test_current_credentials_still_refresh_without_mutating_account(actors):
    response = actors["client"].post("/api/v1/auth/refresh", json={
        "refresh_token": actors["teacher_tokens"]["refresh_token"]})
    assert response.status_code == 200
    headers = {"Authorization": "Bearer " + response.json["access_token"]}
    assert actors["client"].get("/api/v1/auth/me", headers=headers).status_code == 200


@pytest.mark.parametrize("actor", ["super", "teacher"])
def test_reset_fields_cannot_be_written_by_generic_sync(actors, actor):
    from app.models import Admin
    from conftest import change
    target = Admin.query.filter_by(admin_id=actor).first()
    response = actors["client"].post("/api/v1/sync/push", headers=actors[actor], json={
        "changes": [change("admin", {"admin_id": actor, "reset_token": "untrusted-reset",
                    "expire_at": 9999999999999}, record_uuid=target.uuid)]})
    assert response.status_code == 403
    assert Admin.query.filter_by(admin_id=actor).first().reset_token is None
