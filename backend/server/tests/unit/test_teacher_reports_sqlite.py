"""Teacher projections against ephemeral SQLite; no PostgreSQL lock claim."""
import csv
import io
from datetime import datetime

import pytest

from test_session_http_sqlite import actors  # noqa: F401
from test_attendance_sessions import create, state
from test_session_results import correction

URL = "/api/v1/teachers/teacher/session-report"


def read(actors, query=None, suffix="", role="super"):
    return actors["client"].get(URL + suffix, query_string=query, headers=actors[role])


def test_cross_course_frozen_projection_csv_and_reassignment(actors):
    from app import db
    from app.models import Enrollment, Subject
    first = create(actors).json["session"]["session_id"]
    assert state(actors, first, "OPEN", 0).status_code == 200
    assert correction(actors, first).status_code == 201
    second = create(actors, subject="OTHER", role="other").json["session"]["session_id"]
    assert state(actors, second, "OPEN", 0, role="other", subject="OTHER").status_code == 200
    create(actors)  # Never-opened drafts must not change the denominator.
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.get(Subject, "OTHER").instructor_id = "teacher"
    db.session.commit()
    response = read(actors, {"page_size": 1})
    assert response.status_code == 200
    assert response.headers["Cache-Control"] == "no-store"
    data = response.json
    assert data["assignment_scope"] == "CURRENT_COURSE_ASSIGNMENT"
    assert data["opened_sessions"] == data["total"] == 2
    assert data["students"][0]["student_id"] == "S1"
    assert data["students"][0]["present_sessions"] == 1
    assert read(actors, {"page": 2, "page_size": 1}).json["students"][0]["student_id"] == "S2"
    exported = read(actors, suffix=".csv")
    assert exported.status_code == 200
    rows = list(csv.DictReader(io.StringIO(exported.data.decode("utf-8-sig"))))
    assert [row["student_id"] for row in rows] == ["S1", "S2"]
    assert [int(row["eligible_sessions"]) for row in rows] == [1, 1]
    assert int(rows[1]["UNRECORDED"]) == 1
    db.session.get(Subject, "OWN").instructor_id = "other"
    db.session.commit()
    assert [row["student_id"] for row in read(actors).json["students"]] == ["S2"]
    for suffix in ("", ".csv"):
        assert read(actors, {"session_id": first}, suffix).status_code == 404
    db.session.get(Subject, "OTHER").deleted_at = datetime.utcnow()
    db.session.commit()
    assert read(actors).json["opened_sessions"] == read(actors).json["total"] == 0


def test_filters_share_json_csv_and_validate_scope(actors):
    session = create(actors).json["session"]["session_id"]
    assert state(actors, session, "OPEN", 0).status_code == 200
    foreign = create(actors, subject="OTHER", role="other").json["session"]["session_id"]
    for suffix in ("", ".csv"):
        for query in ({"session_id": foreign},):
            assert read(actors, query, suffix).status_code == 404
        for query in ({"date_from": "bad"}, {"session_id": "bad"}, {"student_id": ""},
                      {"date_from": "2026-12-05", "date_to": "2026-12-04"}):
            assert read(actors, query, suffix).status_code == 422
        assert read(actors, {"student_id": "S1", "session_id": session}, suffix).status_code == 200
    assert read(actors, {"student_id": "S2"}).json["students"] == []
    assert read(actors, {"date_to": "2000-01-01"}).json["opened_sessions"] == 0
    assert read(actors, {"session_id": session}).json["filters"]["session_id"] == session
    for query in ({"page": 0}, {"page_size": 101}, {"page": "bad"}):
        assert read(actors, query).status_code == 422
    assert actors["client"].get(URL + "?page=1&page=2", headers=actors["super"]).status_code == 422


def test_super_only_export_audit_and_revoked_identity(actors):
    from app import db
    from app.models import Admin, AuditEvent
    for role in ("teacher", "other"):
        for suffix in ("", ".csv"):
            assert read(actors, suffix=suffix, role=role).status_code == 403
    assert actors["client"].get(URL).status_code == 401
    assert actors["client"].get(URL.replace("/teacher/", "/missing/"), headers=actors["super"]).status_code == 404
    assert read(actors).status_code == 200
    assert AuditEvent.query.count() == 0
    assert read(actors, suffix=".csv").status_code == 200
    event = AuditEvent.query.one()
    assert (event.actor_id, event.action, event.target_type, event.target_id, event.result) == (
        "super", "TEACHER_REPORT_CSV_PREPARE", "ADMIN", "teacher", "SUCCESS")
    db.session.get(Admin, "super").role = "ADMIN"
    db.session.commit()
    assert read(actors).status_code in (401, 403)
    assert AuditEvent.query.count() == 1


def test_teacher_csv_commit_failure_does_not_deliver_success(actors, monkeypatch):
    from app import db
    from app.models import AuditEvent
    def fail_commit():
        db.session.flush()
        raise RuntimeError("Synthetic teacher export commit interruption")
    monkeypatch.setattr(db.session, "commit", fail_commit)
    with pytest.raises(RuntimeError, match="Synthetic teacher export commit interruption"):
        read(actors, suffix=".csv")
    db.session.rollback()
    assert AuditEvent.query.count() == 0
