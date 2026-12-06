"""Student login isolation against real PostgreSQL in the dedicated test container."""
import secrets
from datetime import datetime

import pytest


@pytest.fixture
def student_actor(actors):
    from app import db
    from app.auth import hash_password
    from app.models import StudentAccount
    password = secrets.token_urlsafe(18)
    # Deliberate collision with an existing ADMIN's primary key.
    account = StudentAccount(account_id="teacher", student_id="S1",
                             email="student@example.invalid", password=hash_password(password))
    db.session.add(account)
    db.session.commit()
    login = {"email": account.email, "password": password}
    response = actors["client"].post("/api/v1/auth/login", json=login)
    assert response.status_code == 200
    return {**actors, "login": login, "account": account,
            "tokens": response.json,
            "headers": {"Authorization": "Bearer " + response.json["access_token"]}}


@pytest.mark.parametrize("path", ["/student/me", "/student/me/courses", "/student/me/history"])
def test_self_routes_require_current_student_access_token(student_actor, path):
    from app import db
    actor = student_actor
    client = actor["client"]
    path = "/api/v1" + path
    assert client.get(path).status_code == 401
    assert client.get(path, headers=actor["teacher"]).status_code == 403
    assert client.get(path, headers=actor["super"]).status_code == 403
    assert client.get(path, headers={"Authorization": "Bearer " + actor["tokens"]["refresh_token"]}).status_code == 401
    assert client.get(path, headers=actor["headers"]).status_code == 200
    actor["account"].deleted_at = datetime.utcnow()
    db.session.commit()
    assert client.get(path, headers=actor["headers"]).status_code == 401


def test_self_profile_has_explicit_projection_and_cannot_select_another_student(student_actor):
    from app import db
    actor = student_actor
    student = actor["account"].student
    student.phone = "synthetic-phone"
    student.photo_path = "/private/synthetic-file"
    student.photo_data = b"synthetic-photo"
    db.session.commit()
    response = actor["client"].get("/api/v1/student/me?student_id=S2&account_id=other", headers=actor["headers"])
    assert response.status_code == 200
    assert response.json == {"student": {
        "student_id": "S1", "full_name": "Existing student", "email": None,
        "phone": "synthetic-phone", "login_email": "student@example.invalid", "iris_status": "UNAVAILABLE"}}
    assert actor["client"].get("/student/me", headers=actor["headers"]).json == response.json
    assert actor["client"].get("/api/v1/student/S2", headers=actor["headers"]).status_code == 404
    assert actor["client"].patch("/api/v1/student/me", headers=actor["headers"],
                                  json={"student_id": "S2"}).status_code == 422


def test_student_updates_only_own_contact_without_changing_login(student_actor):
    from app import db
    from app.models import Student
    actor = student_actor
    account = actor["account"]
    credential = account.password
    other = db.session.get(Student, "S2")
    other_contact = (other.email, other.phone)
    response = actor["client"].patch("/api/v1/student/me?student_id=S2", headers=actor["headers"],
                                   json={"email": " contact@example.invalid ", "phone": " synthetic-phone "})
    assert response.status_code == 200
    assert response.json["student"]["email"] == "contact@example.invalid"
    assert response.json["student"]["phone"] == "synthetic-phone"
    assert response.json["student"]["login_email"] == actor["login"]["email"]
    db.session.refresh(account)
    db.session.refresh(other)
    assert account.password == credential and account.student_id == "S1"
    assert (other.email, other.phone) == other_contact
    assert actor["client"].post("/api/v1/auth/login", json=actor["login"]).status_code == 200
    cleared = actor["client"].patch("/api/v1/student/me", headers=actor["headers"],
                                  json={"email": "", "phone": None})
    assert cleared.status_code == 200
    assert cleared.json["student"]["email"] is None and cleared.json["student"]["phone"] is None


@pytest.mark.parametrize("field", ["student_id", "full_name", "login_email", "password", "role",
                                  "class_id", "subject_id", "photo_data", "embedding", "deleted_at"])
def test_contact_update_rejects_protected_fields_atomically(student_actor, field):
    from app import db
    actor = student_actor
    before = actor["account"].student.email
    response = actor["client"].patch("/api/v1/student/me", headers=actor["headers"],
                                   json={"email": "change@example.invalid", field: "forbidden"})
    assert response.status_code == 422
    db.session.refresh(actor["account"].student)
    assert actor["account"].student.email == before


@pytest.mark.parametrize("body", [{}, {"email": "invalid"}, {"email": 12}, {"phone": []},
                                 {"phone": "x" * 51}, {"email": "x" * 250 + "@a.invalid"},
                                 {"phone": "one\ntwo"}])
def test_contact_validation_rejects_invalid_payload(student_actor, body):
    actor = student_actor
    assert actor["client"].patch("/api/v1/student/me", headers=actor["headers"], json=body).status_code == 422


def test_contact_write_requires_current_student_session(student_actor):
    from app import db
    actor = student_actor
    path = "/api/v1/student/me"
    body = {"phone": "synthetic-phone"}
    assert actor["client"].patch(path, json=body).status_code == 401
    for role in ("teacher", "super"):
        assert actor["client"].patch(path, headers=actor[role], json=body).status_code == 403
    assert actor["client"].patch(path, headers=actor["headers"], json=[]).status_code == 400
    actor["account"].deleted_at = datetime.utcnow()
    db.session.commit()
    assert actor["client"].patch(path, headers=actor["headers"], json=body).status_code == 401


def test_self_courses_only_active_memberships_and_subjects_with_bounded_pages(student_actor):
    from app import db
    from app.models import Enrollment, Subject
    actor = student_actor
    db.session.add_all([Subject(subject_id="SECOND", subject_name="Second", time_slot="Synthetic slot"),
                        Subject(subject_id="DELETED", subject_name="Deleted", deleted_at=datetime.utcnow())])
    db.session.flush()
    db.session.add_all([Enrollment(student_id="S1", subject_id="SECOND"),
                        Enrollment(student_id="S1", subject_id="DELETED"),
                        Enrollment(student_id="S1", subject_id="OTHER", deleted_at=datetime.utcnow())])
    db.session.commit()
    path = "/api/v1/student/me/courses?student_id=S2&limit=1"
    response = actor["client"].get(path, headers=actor["headers"])
    assert response.status_code == 200 and response.json["total"] == 2
    assert response.json["has_more"] is True
    assert [row["subject_id"] for row in response.json["items"]] == ["OWN"]
    second = actor["client"].get(path + "&offset=1", headers=actor["headers"]).json
    assert [row["subject_id"] for row in second["items"]] == ["SECOND"]
    assert second["items"][0]["time_slot"] == "Synthetic slot" and not second["has_more"]
    assert set(second["items"][0]) == {"subject_id", "subject_name", "time_slot", "subject_status",
                                       "semester_start_date", "semester_end_date"}
    bounded = actor["client"].get("/api/v1/student/me/courses?limit=999999&offset=-2",
                                   headers=actor["headers"]).json
    assert bounded["limit"] == 100 and bounded["offset"] == 0


def test_self_history_never_exposes_others_and_retains_withdrawn_course_records(student_actor):
    from app import db
    from app.models import CheckinHistory, Enrollment
    actor = student_actor
    db.session.add_all([
        CheckinHistory(student_id="S1", subject_id="OWN", checkin_date="2026-12-01", checkin_time="08:00"),
        CheckinHistory(student_id="S1", subject_id="OWN", checkin_date="01/12/2026", checkin_time="08:01"),
        CheckinHistory(student_id="S2", subject_id="OWN", checkin_date="2026-12-01", checkin_time="08:02"),
        CheckinHistory(student_id="S1", subject_id="OTHER", checkin_date="2026-12-02", checkin_time="09:00"),
        CheckinHistory(student_id="S1", subject_id="OWN", deleted_at=datetime.utcnow()),
    ])
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.commit()
    path = "/api/v1/student/me/history?student_id=S2&limit=1"
    first = actor["client"].get(path, headers=actor["headers"]).json
    assert first["total"] == 3 and first["has_more"]
    assert first["items"][0]["subject_id"] == "OTHER"
    second = actor["client"].get(path + "&offset=1", headers=actor["headers"]).json
    assert second["items"][0]["checkin_time"] == "08:01"
    assert set(second["items"][0]) == {"checkin_id", "subject_id", "checkin_date", "checkin_time"}
    filtered = actor["client"].get("/api/v1/student/me/history?subject_id=OWN", headers=actor["headers"]).json
    assert filtered["total"] == 2
    assert {row["checkin_time"] for row in filtered["items"]} == {"08:00", "08:01"}
    assert actor["client"].get("/api/v1/student/me/history?subject_id=UNKNOWN",
                                headers=actor["headers"]).json["total"] == 0


def test_student_login_me_and_refresh_project_only_linked_identity(student_actor):
    from app.auth import decode_jwt_token
    actor = student_actor
    assert "admin" not in actor["tokens"]
    expected = {"account_id": "teacher", "student_id": "S1", "email": "student@example.invalid",
                "full_name": "Existing student", "role": "STUDENT"}
    assert actor["tokens"]["student"] == expected
    payload = decode_jwt_token(actor["tokens"]["access_token"])
    assert payload["principal_type"] == "student" and payload["role"] == "STUDENT"
    me = actor["client"].get("/api/v1/auth/me", headers=actor["headers"])
    assert me.status_code == 200 and me.json == {"student": expected}
    refresh = actor["client"].post("/api/v1/auth/refresh", json={
        "refresh_token": actor["tokens"]["refresh_token"]})
    assert refresh.status_code == 200
    assert actor["client"].get("/api/v1/auth/me", headers={
        "Authorization": "Bearer " + refresh.json["access_token"]}).json == {"student": expected}


@pytest.mark.parametrize("method,path,body", [
    ("get", "/api/v1/students", None),
    ("get", "/api/v1/subjects", None),
    ("get", "/api/v1/sync/pull", None),
    ("post", "/api/v1/sync/push", {"changes": []}),
    ("post", "/api/v1/email/report", {}),
    ("post", "/api/v1/email/account-notification", {}),
])
def test_student_token_cannot_access_staff_routes_even_with_same_id(student_actor, method, path, body):
    response = getattr(student_actor["client"], method)(path, headers=student_actor["headers"], json=body)
    assert response.status_code in {401, 403}


@pytest.mark.parametrize("mutation", ["password", "email", "student_id", "student_uuid", "account_deleted", "student_deleted"])
def test_student_session_revoked_after_identity_or_credential_change(student_actor, mutation):
    from app import db
    from app.auth import hash_password
    actor = student_actor
    account = actor["account"]
    if mutation == "password":
        account.password = hash_password(secrets.token_urlsafe(18))
    elif mutation == "email":
        account.email = "new@example.invalid"
    elif mutation == "student_id":
        account.student_id = "S2"
    elif mutation == "student_uuid":
        account.student.uuid = secrets.token_hex(16)
    elif mutation == "account_deleted":
        account.deleted_at = datetime.utcnow()
    else:
        account.student.deleted_at = datetime.utcnow()
    db.session.commit()
    # Flask-SQLAlchemy removes the session between requests; force a fresh linked row here too.
    db.session.expire_all()
    assert actor["client"].get("/api/v1/auth/me", headers=actor["headers"]).status_code == 401
    assert actor["client"].post("/api/v1/auth/refresh", json={
        "refresh_token": actor["tokens"]["refresh_token"]}).status_code == 401


def test_attendance_password_is_never_a_login_credential(student_actor):
    from app import db
    from app.auth import hash_password
    actor = student_actor
    attendance_password = secrets.token_urlsafe(18)
    actor["account"].student.checkin_password = hash_password(attendance_password)
    db.session.commit()
    response = actor["client"].post("/api/v1/auth/login", json={
        "email": actor["login"]["email"], "password": attendance_password})
    assert response.status_code == 401


def test_staff_identifier_precedence_never_falls_back_to_student(student_actor):
    from app import db
    from app.models import Admin
    actor = student_actor
    account = actor["account"]
    account.email = Admin.query.filter_by(admin_id="teacher").one().email
    db.session.commit()
    response = actor["client"].post("/api/v1/auth/login", json={
        "email": account.email, "password": actor["login"]["password"]})
    assert response.status_code == 401
    # The existing staff account still authenticates with its own credentials.
    response = actor["client"].post("/api/v1/auth/login", json=actor["credentials"]["teacher"])
    assert response.status_code == 200 and "admin" in response.json and "student" not in response.json


@pytest.mark.parametrize("target", ["account", "student"])
def test_disabled_student_cannot_login(student_actor, target):
    from app import db
    account = student_actor["account"]
    (account if target == "account" else account.student).deleted_at = datetime.utcnow()
    db.session.commit()
    assert student_actor["client"].post("/api/v1/auth/login", json=student_actor["login"]).status_code == 401


def test_student_account_credentials_are_not_in_sync_pull(student_actor):
    actor = student_actor
    response = actor["client"].get("/api/v1/sync/pull", headers=actor["super"])
    assert response.status_code == 200
    assert "student_accounts" not in response.json
    assert "student@example.invalid" not in response.get_data(as_text=True)


def test_student_cannot_reuse_refresh_as_access_or_access_as_refresh(student_actor):
    actor = student_actor
    assert actor["client"].get("/api/v1/auth/me", headers={
        "Authorization": "Bearer " + actor["tokens"]["refresh_token"]}).status_code == 401
    assert actor["client"].post("/api/v1/auth/refresh", json={
        "refresh_token": actor["tokens"]["access_token"]}).status_code == 401


@pytest.fixture
def reset_mail(monkeypatch):
    from app import routes
    sent = []
    monkeypatch.setattr(routes, "_reset_smtp_config", lambda: object())
    monkeypatch.setattr(routes, "_send_reset_email", lambda email, code, config: sent.append((email, code)))
    return sent


def test_student_email_reset_reuses_flow_and_revokes_old_sessions(student_actor, reset_mail):
    import hashlib
    from app import db
    from app.auth import verify_password
    actor = student_actor
    client, email = actor["client"], actor["login"]["email"]
    endpoint = "/api/v1/auth/password-reset/"
    response = client.post(endpoint + "request", json={"email": email})
    assert response.status_code == 200
    assert len(reset_mail) == 1
    code = reset_mail[0][1]
    db.session.refresh(actor["account"])
    assert actor["account"].reset_token == hashlib.sha256(code.encode()).hexdigest()
    # Repeated requests keep the pending code instead of sending another email.
    assert client.post(endpoint + "request", json={"email": email}).status_code == 200
    assert len(reset_mail) == 1
    assert client.post(endpoint + "verify", json={"email": email, "code": "wrong"}).status_code == 400
    assert client.post(endpoint + "verify", json={"email": email, "code": code}).status_code == 200
    password = secrets.token_urlsafe(18)
    assert client.post(endpoint + "confirm", json={"email": email, "code": code, "password": password}).status_code == 200
    db.session.refresh(actor["account"])
    assert verify_password(password, actor["account"].password)
    assert actor["account"].reset_token is None and actor["account"].expire_at is None
    assert client.post(endpoint + "confirm", json={"email": email, "code": code, "password": password}).status_code == 400
    assert client.get("/api/v1/auth/me", headers=actor["headers"]).status_code == 401
    assert client.post("/api/v1/auth/refresh", json={"refresh_token": actor["tokens"]["refresh_token"]}).status_code == 401
    assert client.post("/api/v1/auth/login", json=actor["login"]).status_code == 401
    assert client.post("/api/v1/auth/login", json={"email": email, "password": password}).status_code == 200


@pytest.mark.parametrize("invalid", ["expired", "account_deleted", "student_deleted"])
def test_student_reset_rejects_expired_or_disabled_identity(student_actor, reset_mail, invalid):
    import hashlib
    import time
    from app import db
    actor = student_actor
    account = actor["account"]
    code = secrets.token_urlsafe(24)
    account.reset_token = hashlib.sha256(code.encode()).hexdigest()
    account.expire_at = int(time.time() * 1000) + (-1000 if invalid == "expired" else 120000)
    if invalid == "account_deleted":
        account.deleted_at = datetime.utcnow()
    elif invalid == "student_deleted":
        account.student.deleted_at = datetime.utcnow()
    original_password = account.password
    db.session.commit()
    body = {"email": account.email, "code": code, "password": secrets.token_urlsafe(18)}
    for action in ("verify", "confirm"):
        assert actor["client"].post("/api/v1/auth/password-reset/" + action, json=body).status_code == 400
    db.session.refresh(account)
    assert account.password == original_password


def test_student_reset_mail_failure_clears_pending_code(student_actor, reset_mail, monkeypatch):
    from app import db, routes
    def fail_mail(*args):
        raise OSError("Synthetic mail failure")
    monkeypatch.setattr(routes, "_send_reset_email", fail_mail)
    actor = student_actor
    assert actor["client"].post("/api/v1/auth/password-reset/request", json={"email": actor["login"]["email"]}).status_code == 503
    db.session.refresh(actor["account"])
    assert actor["account"].reset_token is None and actor["account"].expire_at is None


def test_reset_uses_staff_precedence_and_generic_unknown_response(student_actor, reset_mail):
    from app import db
    from app.models import Admin
    actor = student_actor
    staff = db.session.get(Admin, "teacher")
    actor["account"].email = staff.email
    db.session.commit()
    client = actor["client"]
    known = client.post("/api/v1/auth/password-reset/request", json={"email": staff.email})
    unknown = client.post("/api/v1/auth/password-reset/request", json={"email": "unknown@example.invalid"})
    assert known.status_code == unknown.status_code == 200 and known.json == unknown.json
    assert len(reset_mail) == 1
    db.session.refresh(actor["account"])
    db.session.refresh(staff)
    assert actor["account"].reset_token is None and staff.reset_token is not None
