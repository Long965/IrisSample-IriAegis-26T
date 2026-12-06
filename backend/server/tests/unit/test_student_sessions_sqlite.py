"""Own-session HTTP isolation with synthetic SQLite data; no PostgreSQL locks."""
import secrets
from datetime import datetime, timedelta
from uuid import uuid4

from test_session_http_sqlite import actors
from test_attendance_sessions import create, state, payload
from test_session_results import correction

URL = "/api/v1/student/me/sessions"


def student_headers(student_id="S1"):
    from app import db
    from app.auth import create_student_token, hash_password
    from app.models import StudentAccount
    account = StudentAccount(student_id=student_id, email=student_id + "@example.invalid",
                             password=hash_password(secrets.token_urlsafe(18)))
    db.session.add(account)
    db.session.commit()
    return {"Authorization": "Bearer " + create_student_token(account)}


def test_own_sessions_survive_withdrawal_and_match_staff_report(actors):
    from app import db
    from app.models import Enrollment
    client = actors["client"]
    headers = student_headers()
    first = create(actors).json["session"]["session_id"]
    second = create(actors).json["session"]["session_id"]
    future = create(actors, payload(datetime.utcnow() + timedelta(days=1)))
    assert future.status_code == 201
    for sid in (first, second):
        assert state(actors, sid, "OPEN", 0).status_code == 200
    assert correction(actors, first).status_code == 201
    assert state(actors, first, "CLOSED", 1).status_code == 200
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.commit()
    assert state(actors, first, "OPEN", 2).status_code == 200
    empty = create(actors).json["session"]["session_id"]
    assert state(actors, empty, "OPEN", 0).status_code == 200
    # A different student's session must never contribute to this denominator.
    other = create(actors, subject="OTHER", role="other").json["session"]["session_id"]
    assert state(actors, other, "OPEN", 0, role="other", subject="OTHER").status_code == 200
    data = client.get(URL + "?limit=1", headers=headers).json
    assert data["student_id"] == "S1" and data["total"] == 2 and data["has_more"]
    assert len(data["items"]) == 1 and data["items"][0]["subject_id"] == "OWN"
    report = client.get("/api/v1/subjects/OWN/session-report", headers=actors["teacher"]).json
    assert data["summary"] == report["students"][0]
    assert data["summary"]["present_percent"] == 50.0
    page2 = client.get(URL + "?limit=1&offset=1", headers=headers).json
    assert page2["items"][0]["session_id"] != data["items"][0]["session_id"]
    assert page2["summary"] == data["summary"] and not page2["has_more"]
    assert set(data["items"][0]) == {"session_id", "subject_id", "subject_name", "title",
                                       "starts_at", "ends_at", "state", "status", "method"}


def test_student_session_identity_and_strict_query(actors):
    client = actors["client"]
    headers = student_headers()
    assert client.get(URL).status_code == 401
    assert client.get(URL, headers=actors["super"]).status_code == 403
    for query in ("student_id=S2", "subject_id=OTHER", "offset=-1", "limit=101", "limit=0", "offset=no"):
        assert client.get(URL + "?" + query, headers=headers).status_code == 422
    data = client.get(URL, headers=headers).json
    assert data["items"] == [] and data["total"] == 0
    assert data["summary"]["present_percent"] is None
    assert data["summary"]["eligible_sessions"] == 0
    assert all(value == 0 for value in data["summary"]["counts"].values())
    # Revocation applies to this endpoint too.
    from app import db
    from app.models import StudentAccount
    StudentAccount.query.filter_by(student_id="S1").first().password = secrets.token_urlsafe(32)
    db.session.commit()
    assert client.get(URL, headers=headers).status_code == 401
