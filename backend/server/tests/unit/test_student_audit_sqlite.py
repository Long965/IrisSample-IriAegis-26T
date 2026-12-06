"""Synthetic in-memory HTTP audit checks; not PostgreSQL migration/locking evidence."""
import secrets
from uuid import UUID

import pytest
from sqlalchemy.exc import IntegrityError

from test_session_http_sqlite import actors  # noqa: F401
from test_student_account_management import (
    account_url, provision,
    test_provision_projection_and_student_login,
    test_management_requires_super_admin,
    test_reset_revokes_student_sessions_and_reset_code,
    test_provision_conflicts_do_not_overwrite_accounts,
    test_invalid_management_payloads_leave_no_accounts,
    test_inactive_or_missing_student_and_account_cannot_be_managed,
)


def test_account_and_contact_audit_contains_metadata_only(actors):
    from app import db
    from app.auth import create_student_token
    from app.models import AuditEvent, StudentAccount
    response, credentials = provision(actors)
    assert response.status_code == 201
    account = StudentAccount.query.filter_by(student_id="S1").one()
    old_hash = account.password
    token = create_student_token(account)
    password = secrets.token_urlsafe(22)
    assert actors["client"].post(account_url(reset=True), headers=actors["super"],
        json={"password": password}).status_code == 200
    headers = {"Authorization": "Bearer " + create_student_token(account)}
    contact = {"email": "private-contact@example.invalid", "phone": "private-contact-phone"}
    assert actors["client"].patch("/api/v1/student/me", headers=headers, json=contact).status_code == 200
    events = AuditEvent.query.order_by(AuditEvent.occurred_at).all()
    assert [(e.actor_type, e.actor_id, e.action, e.target_type, e.target_id, e.result) for e in events] == [
        ("ADMIN", "super", "STUDENT_ACCOUNT_CREATE", "STUDENT", "S1", "SUCCESS"),
        ("ADMIN", "super", "STUDENT_PASSWORD_RESET", "STUDENT", "S1", "SUCCESS"),
        ("STUDENT", account.account_id, "STUDENT_CONTACT_UPDATE", "STUDENT", "S1", "SUCCESS"),
    ]
    assert len({e.request_id for e in events}) == 3
    for event in events:
        assert UUID(event.request_id).version == 4
        assert event.occurred_at is not None
        assert set(event.__table__.columns.keys()) == {
            "event_id", "request_id", "actor_type", "actor_id", "action", "target_type",
            "target_id", "result", "occurred_at"}
    stored = str([{c.name: getattr(e, c.name) for c in e.__table__.columns} for e in events])
    sensitive_values = (credentials["password"], credentials["email"], old_hash, password,
                        account.password, token, *contact.values())
    # Avoid printing secret values through pytest assertion introspection on failure.
    contains_secret = any(value in stored for value in sensitive_values)
    assert contains_secret is False


def test_rejected_account_and_contact_writes_do_not_claim_success(actors):
    from app.auth import create_student_token
    from app.models import AuditEvent, StudentAccount
    assert actors["client"].post(account_url(), headers=actors["teacher"],
        json={"email": "denied@example.invalid", "password": secrets.token_urlsafe(18)}).status_code == 403
    assert actors["client"].post(account_url(), headers=actors["super"], json={}).status_code == 422
    assert actors["client"].post(account_url("missing"), headers=actors["super"],
        json={"email": "missing@example.invalid", "password": secrets.token_urlsafe(18)}).status_code == 404
    assert AuditEvent.query.count() == 0
    assert provision(actors)[0].status_code == 201
    assert provision(actors)[0].status_code == 409
    account = StudentAccount.query.filter_by(student_id="S1").one()
    headers = {"Authorization": "Bearer " + create_student_token(account)}
    assert actors["client"].patch("/api/v1/student/me", headers=headers,
        json={"student_id": "S2"}).status_code == 422
    assert AuditEvent.query.count() == 1


def test_account_and_audit_rollback_together_on_commit_failure(actors, monkeypatch):
    from app import db
    from app.models import AuditEvent, StudentAccount

    def fail_commit():
        db.session.flush()
        raise IntegrityError("synthetic commit failure", None, Exception("synthetic"))

    monkeypatch.setattr(db.session, "commit", fail_commit)
    assert provision(actors)[0].status_code == 409
    assert StudentAccount.query.count() == 0
    assert AuditEvent.query.count() == 0


@pytest.mark.parametrize("revocation", ["password", "account", "student"])
def test_staff_routes_distinguish_forbidden_from_revoked_student_session(actors, revocation):
    from datetime import datetime
    from app import db
    from app.auth import create_student_token, hash_password
    from app.models import StudentAccount
    assert provision(actors)[0].status_code == 201
    account = StudentAccount.query.filter_by(student_id="S1").one()
    headers = {"Authorization": "Bearer " + create_student_token(account)}
    urls = ("/api/v1/students", "/api/v1/subjects", account_url())
    for url in urls:
        response = actors["client"].get(url, headers=headers)
        assert response.status_code == 403
        assert response.json["error"]["code"] == "FORBIDDEN"
    if revocation == "password":
        account.password = hash_password(secrets.token_urlsafe(18))
    elif revocation == "account":
        account.deleted_at = datetime.utcnow()
    else:
        account.student.deleted_at = datetime.utcnow()
    db.session.commit()
    for url in urls:
        response = actors["client"].get(url, headers=headers)
        assert response.status_code == 401
        assert response.json["error"]["code"] == "INVALID_TOKEN"
