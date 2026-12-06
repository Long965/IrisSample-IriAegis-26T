"""Super Admin Student account lifecycle, using the dedicated PostgreSQL fixture."""
import secrets
from datetime import datetime

import pytest


def account_url(student="S1", reset=False):
    return "/api/v1/students/" + student + "/account" + ("/reset-password" if reset else "")


def provision(actor, student="S1", email="new-student@example.invalid"):
    password = secrets.token_urlsafe(18)
    response = actor["client"].post(account_url(student), headers=actor["super"],
                                    json={"email": email, "password": password})
    return response, {"email": email, "password": password}


def test_provision_projection_and_student_login(actors):
    from app import db
    from app.models import Student, StudentAccount
    actor = actors
    before = db.session.get(Student, "S1").to_dict()
    response = actor["client"].get(account_url(), headers=actor["super"])
    assert response.json == {"account": {"student_id": "S1", "email": None, "status": "NONE"}}
    response, login = provision(actor)
    assert response.status_code == 201
    assert response.json == {"account": {"student_id": "S1", "email": login["email"], "status": "ACTIVE"}}
    assert actor["client"].get(account_url(), headers=actor["super"]).json == response.json
    account = StudentAccount.query.filter_by(student_id="S1").one()
    assert account.password != login["password"]
    assert db.session.get(Student, "S1").to_dict() == before
    logged = actor["client"].post("/api/v1/auth/login", json=login)
    assert logged.status_code == 200 and logged.json["student"]["role"] == "STUDENT"


@pytest.mark.parametrize("method,reset", [("get", False), ("post", False), ("post", True)])
def test_management_requires_super_admin(actors, method, reset):
    client = actors["client"]
    payload = {"password": secrets.token_urlsafe(18)}
    if not reset:
        payload["email"] = "student@example.invalid"
    request = getattr(client, method)
    assert request(account_url(reset=reset), json=payload).status_code == 401
    for role in ("teacher", "other"):
        assert request(account_url(reset=reset), json=payload, headers=actors[role]).status_code == 403
    response, login = provision(actors)
    assert response.status_code == 201
    logged = client.post("/api/v1/auth/login", json=login)
    denied = request(account_url(reset=reset), json=payload,
                     headers={"Authorization": "Bearer " + logged.json["access_token"]})
    assert denied.status_code == 403


def test_reset_revokes_student_sessions_and_reset_code(actors):
    from app import db
    from app.models import StudentAccount
    actor = actors
    response, login = provision(actor)
    assert response.status_code == 201
    tokens = actor["client"].post("/api/v1/auth/login", json=login).json
    account = StudentAccount.query.filter_by(student_id="S1").one()
    account.reset_token, account.expire_at = "synthetic-digest", 9999999999999
    db.session.commit()
    password = secrets.token_urlsafe(18)
    reset = actor["client"].post(account_url(reset=True), headers=actor["super"], json={"password": password})
    assert reset.status_code == 200
    assert set(reset.json["account"]) == {"student_id", "email", "status"}
    db.session.refresh(account)
    assert account.reset_token is None and account.expire_at is None
    assert actor["client"].post("/api/v1/auth/login", json=login).status_code == 401
    assert actor["client"].post("/api/v1/auth/login", json={**login, "password": password}).status_code == 200
    assert actor["client"].get("/api/v1/student/me", headers={
        "Authorization": "Bearer " + tokens["access_token"]}).status_code == 401
    assert actor["client"].post("/api/v1/auth/refresh", json={"refresh_token": tokens["refresh_token"]}).status_code == 401


def test_provision_conflicts_do_not_overwrite_accounts(actors):
    from app import db
    from app.models import StudentAccount
    response, login = provision(actors)
    assert response.status_code == 201
    credential = StudentAccount.query.filter_by(student_id="S1").one().password
    for student, email in [("S1", "different@example.invalid"), ("S2", login["email"]),
                           ("S2", "teacher@example.invalid")]:
        assert provision(actors, student, email)[0].status_code == 409
    db.session.expire_all()
    assert StudentAccount.query.count() == 1
    assert StudentAccount.query.filter_by(student_id="S1").one().password == credential


@pytest.mark.parametrize("reset,payload", [
    (False, {}), (False, {"email": "invalid", "password": "synthetic"}),
    (False, {"email": "ok@example.invalid", "password": "short"}),
    (False, {"email": "ok@example.invalid", "password": "synthetic", "role": "SUPER_ADMIN"}),
    (False, {"email": None, "password": "synthetic"}),
    (True, {}), (True, {"password": 123456}),
    (True, {"password": "synthetic", "student_id": "S2"}),
])
def test_invalid_management_payloads_leave_no_accounts(actors, reset, payload):
    from app.models import StudentAccount
    assert actors["client"].post(account_url(reset=reset), headers=actors["super"], json=payload).status_code == 422
    assert StudentAccount.query.count() == 0


def test_inactive_or_missing_student_and_account_cannot_be_managed(actors):
    from app import db
    from app.models import Student, StudentAccount
    assert provision(actors, "missing")[0].status_code == 404
    assert actors["client"].post(account_url(reset=True), headers=actors["super"],
                                  json={"password": secrets.token_urlsafe(18)}).status_code == 404
    assert provision(actors)[0].status_code == 201
    account = StudentAccount.query.filter_by(student_id="S1").one()
    account.deleted_at = datetime.utcnow()
    db.session.commit()
    assert actors["client"].get(account_url(), headers=actors["super"]).json["account"]["status"] == "DISABLED"
    assert provision(actors)[0].status_code == 409
    assert actors["client"].post(account_url(reset=True), headers=actors["super"],
                                  json={"password": secrets.token_urlsafe(18)}).status_code == 404
    db.session.get(Student, "S1").deleted_at = datetime.utcnow()
    db.session.commit()
    assert actors["client"].get(account_url(), headers=actors["super"]).status_code == 404
