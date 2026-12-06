"""Isolated aggregate/auth regressions; SQLite does not verify PostgreSQL locks."""
from datetime import datetime, timedelta

from test_session_http_sqlite import actors
from test_attendance_sessions import create, payload, state
from test_session_results import correction

URL = "/api/v1/dashboard/session-summary"


def test_dashboard_scope_frozen_roster_reopening_and_zero(actors):
    from app import db
    from app.models import Enrollment, Subject
    client = actors["client"]
    get = lambda role: client.get(URL, headers=actors[role])
    empty = get("teacher")
    assert empty.status_code == 200
    assert empty.headers["Cache-Control"] == "no-store"
    assert empty.json["eligible_entries"] == 0
    assert empty.json["present_percent"] is None
    first = create(actors).json["session"]["session_id"]
    second = create(actors).json["session"]["session_id"]
    create(actors, payload(datetime.utcnow() + timedelta(days=1)))
    foreign = create(actors, subject="OTHER", role="other").json["session"]["session_id"]
    assert state(actors, first, "OPEN", 0).status_code == 200
    assert state(actors, second, "OPEN", 0).status_code == 200
    assert state(actors, foreign, "OPEN", 0, subject="OTHER", role="other").status_code == 200
    assert correction(actors, first).status_code == 201
    assert state(actors, first, "CLOSED", 1).status_code == 200
    assert state(actors, first, "OPEN", 2).status_code == 200
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.commit()
    data = get("teacher").json
    assert data["scope"] == "OWNED" and data["actor_id"] == "teacher"
    assert (data["total_sessions"], data["opened_sessions"]) == (3, 2)
    assert data["states"] == {"DRAFT": 1, "OPEN": 2, "CLOSED": 0}
    assert data["counts"] == {"ON_TIME": 1, "LATE": 0, "ABSENT": 0, "EXCUSED": 0, "UNRECORDED": 1}
    assert (data["eligible_entries"], data["present_entries"], data["present_percent"]) == (2, 1, 50.0)
    overall = get("super").json
    assert overall["scope"] == "GLOBAL"
    assert (overall["total_sessions"], overall["eligible_entries"]) == (4, 3)
    assert overall["present_percent"] == 33.33
    # Scope follows current assignment, not session creator or token claims.
    db.session.get(Subject, "OWN").instructor_id = "other"
    db.session.commit()
    assert get("teacher").json["total_sessions"] == 0
    assert get("other").json["total_sessions"] == 4
    db.session.get(Subject, "OWN").deleted_at = datetime.utcnow()
    db.session.commit()
    assert get("super").json["total_sessions"] == 1


def test_dashboard_rejects_filters_and_revoked_staff(actors):
    from app import db
    from app.models import Admin
    client = actors["client"]
    assert client.get(URL).status_code == 401
    for query in ("subject_id=OTHER", "actor_id=super", "scope=GLOBAL", "page=1"):
        assert client.get(URL + "?" + query, headers=actors["teacher"]).status_code == 422
    db.session.get(Admin, "teacher").role = "STUDENT"
    db.session.commit()
    assert client.get(URL, headers=actors["teacher"]).status_code in (401, 403)
