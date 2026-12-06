"""Authoritative PostgreSQL result/correction cases, isolated DB only."""
from uuid import uuid4

from test_attendance_sessions import create, state, url


def correction(actors, session, data=None, student="S1", role="teacher"):
    data = data if data is not None else {"event_id": str(uuid4()), "status": "ON_TIME",
                                         "reason": "Synthetic correction", "expected_version": 0}
    return actors["client"].post(url(session=session, suffix="/results/" + student + "/corrections"),
                                  json=data, headers=actors[role])


def test_correction_audit_retry_conflict_and_reopen(actors):
    from app.models import SessionResult, SessionResultEvent
    session = create(actors).json["session"]["session_id"]
    assert state(actors, session, "OPEN", 0).status_code == 200
    first = {"event_id": str(uuid4()), "status": "ON_TIME", "reason": "Initial manual entry", "expected_version": 0}
    assert correction(actors, session, first).status_code == 201
    assert correction(actors, session, first).status_code == 200
    assert correction(actors, session, {**first, "reason": "Changed"}).status_code == 409
    assert correction(actors, session).status_code == 409
    assert state(actors, session, "CLOSED", 1).status_code == 200
    second = {"event_id": str(uuid4()), "status": "LATE", "reason": "Corrected after review", "expected_version": 1}
    assert correction(actors, session, second).status_code == 201
    assert state(actors, session, "OPEN", 2).status_code == 200
    row = SessionResult.query.one()
    assert (row.status, row.method, row.version) == ("LATE", "MANUAL", 2)
    events = SessionResultEvent.query.order_by(SessionResultEvent.version).all()
    assert [(e.before_status, e.after_status) for e in events] == [(None, "ON_TIME"), ("ON_TIME", "LATE")]
    history = actors["client"].get(url(session=session, suffix="/results/S1/history"), headers=actors["teacher"])
    assert len(history.json["history"]) == 2


def test_correction_requires_frozen_roster_opening_reason_and_scope(actors):
    session = create(actors).json["session"]["session_id"]
    assert correction(actors, session).status_code == 409
    assert state(actors, session, "OPEN", 0).status_code == 200
    assert correction(actors, session, student="S2").status_code == 409
    assert correction(actors, session, role="other").status_code == 403
    for patch in [{"reason": ""}, {"method": "IRIS"}, {"method": "FACE"}, {"status": "PRESENT"}, {"expected_version": True}]:
        data = {"event_id": str(uuid4()), "status": "ON_TIME", "reason": "Synthetic", "expected_version": 0, **patch}
        assert correction(actors, session, data).status_code == 422


def test_unrecorded_and_zero_attendance_are_explicit(actors):
    from app import db
    from app.models import Enrollment
    session = create(actors).json["session"]["session_id"]
    assert state(actors, session, "OPEN", 0).status_code == 200
    response = actors["client"].get(url(session=session, suffix="/results"), headers=actors["teacher"])
    assert response.json["summary"]["roster_count"] == 1
    assert response.json["summary"]["counts"]["UNRECORDED"] == 1
    assert response.json["results"][0]["result"] is None
    # Withdrawing after first open must not rewrite the denominator.
    from datetime import datetime
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.commit()
    assert correction(actors, session).status_code == 201
    response = actors["client"].get(url(session=session, suffix="/results"), headers=actors["teacher"])
    assert response.json["summary"]["roster_count"] == 1
    assert response.json["summary"]["counts"]["ON_TIME"] == 1
