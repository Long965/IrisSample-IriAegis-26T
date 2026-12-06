"""Session lifecycle integration; run only with isolated_app PostgreSQL guard."""
from datetime import datetime, timedelta
from uuid import uuid4

import pytest


def url(subject="OWN", session=None, suffix=""):
    path = "/api/v1/subjects/" + subject + "/sessions"
    return path + ("/" + session if session else "") + suffix


def payload(start=None):
    start = start or datetime.utcnow() - timedelta(minutes=5)
    return {"session_id": str(uuid4()), "title": "Synthetic session",
            "starts_at": start.isoformat() + "Z",
            "ends_at": (start + timedelta(hours=2)).isoformat() + "Z"}


def create(actors, data=None, subject="OWN", role="teacher"):
    return actors["client"].post(url(subject), json=payload() if data is None else data, headers=actors[role])


def state(actors, session, target, version, role="teacher", subject="OWN"):
    return actors["client"].post(url(subject, session, "/state"), headers=actors[role],
                                 json={"state": target, "expected_version": version})


def test_multiple_sessions_same_day_and_retry_identity(actors):
    data = payload()
    response = create(actors, data)
    assert response.status_code == 201
    assert create(actors, data).status_code == 200
    assert create(actors, {**data, "title": "Different"}).status_code == 409
    assert create(actors).status_code == 201
    listed = actors["client"].get(url(), headers=actors["teacher"])
    assert listed.json["total"] == 2
    assert {row["state"] for row in listed.json["sessions"]} == {"DRAFT"}


def test_close_reopen_keeps_first_roster_and_state_history(actors):
    from app import db
    from app.models import Enrollment, SessionRoster, SessionStateEvent, Student
    session = create(actors).json["session"]["session_id"]
    first = state(actors, session, "OPEN", 0)
    assert first.status_code == 200
    first_opened = first.json["session"]["opened_at"]
    assert state(actors, session, "OPEN", 0).status_code == 200
    assert SessionStateEvent.query.filter_by(session_id=session).count() == 1
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.get(Student, "S1").full_name = "Changed after opening"
    db.session.add(Enrollment(student_id="S2", subject_id="OWN"))
    db.session.commit()
    assert state(actors, session, "CLOSED", 1).status_code == 200
    reopened = state(actors, session, "OPEN", 2)
    assert reopened.status_code == 200
    assert reopened.json["session"]["opened_at"] == first_opened
    assert reopened.json["session"]["version"] == 3
    assert reopened.json["session"]["closed_at"] is None
    roster = SessionRoster.query.filter_by(session_id=session).all()
    assert [(r.student_id, r.student_name) for r in roster] == [("S1", "Existing student")]
    assert SessionStateEvent.query.filter_by(session_id=session).count() == 3
    assert state(actors, session, "CLOSED", 1).status_code == 409
    assert SessionStateEvent.query.filter_by(session_id=session).count() == 3


def test_empty_roster_stays_empty_on_reopen(actors):
    from app import db
    from app.models import Enrollment, SessionRoster
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.commit()
    session = create(actors).json["session"]["session_id"]
    assert state(actors, session, "OPEN", 0).status_code == 200
    assert state(actors, session, "CLOSED", 1).status_code == 200
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = None
    db.session.commit()
    assert state(actors, session, "OPEN", 2).status_code == 200
    assert SessionRoster.query.filter_by(session_id=session).count() == 0


def test_future_and_draft_close_do_not_create_snapshot(actors):
    from app.models import SessionRoster, SessionStateEvent
    session = create(actors, payload(datetime.utcnow() + timedelta(days=1))).json["session"]["session_id"]
    assert state(actors, session, "CLOSED", 0).status_code == 422
    assert state(actors, session, "OPEN", 0).status_code == 409
    assert SessionRoster.query.filter_by(session_id=session).count() == 0
    assert SessionStateEvent.query.filter_by(session_id=session).count() == 0


def test_outside_semester_is_rejected(actors):
    from app import db
    from app.models import Subject
    subject = db.session.get(Subject, "OWN")
    subject.semester_start_date, subject.semester_end_date = "2020-01-01", "2020-12-31"
    db.session.commit()
    session = create(actors).json["session"]["session_id"]
    assert state(actors, session, "OPEN", 0).status_code == 409


@pytest.mark.parametrize("role,subject,expected", [("other", "OWN", 403), ("teacher", "OTHER", 403),
                                                   ("super", "OTHER", 201)])
def test_assignment_scope(actors, role, subject, expected):
    assert create(actors, subject=subject, role=role).status_code == expected


def test_reassignment_revokes_session_management(actors):
    from app import db
    from app.models import Subject
    session = create(actors).json["session"]["session_id"]
    db.session.get(Subject, "OWN").instructor_id = "other"
    db.session.commit()
    assert state(actors, session, "OPEN", 0).status_code == 403
    assert state(actors, session, "OPEN", 0, role="other").status_code == 200
    assert actors["client"].get(url(session=session, suffix="/roster"), headers=actors["teacher"]).status_code == 403


def test_strict_payload_and_no_legacy_mutation(actors):
    from app.models import CheckinHistory
    assert actors["client"].post(url(), json=payload()).status_code == 401
    for data in [[], {}, {**payload(), "state": "OPEN"}, {**payload(), "starts_at": "2026-12-04T09:00:00"}]:
        assert create(actors, data).status_code in {400, 422}
    session = create(actors).json["session"]["session_id"]
    response = actors["client"].post(url(session=session, suffix="/state"), headers=actors["teacher"],
                                      json={"state": "OPEN", "expected_version": True})
    assert response.status_code == 422
    assert CheckinHistory.query.count() == 0
