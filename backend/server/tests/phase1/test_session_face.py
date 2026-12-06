"""Teacher-device FACE assertions; no biometric hardware or server verifier."""
from datetime import datetime, timedelta
from uuid import uuid4
from test_attendance_sessions import create, state, url, payload
from test_session_results import correction


def face(actors, session, data=None, student="S1", role="teacher"):
    return actors["client"].post(url(session=session, suffix="/results/" + student + "/face"),
        json=data if data is not None else {"event_id": str(uuid4()), "expected_session_version": 1},
        headers=actors[role])


def test_face_duplicate_retry_audit_and_same_day_sessions(actors):
    from app.models import SessionResult, SessionResultEvent
    session = create(actors).json["session"]["session_id"]
    assert state(actors, session, "OPEN", 0).status_code == 200
    event = {"event_id": str(uuid4()), "expected_session_version": 1}
    response = face(actors, session, event)
    assert response.status_code == 201
    assert response.json["result"]["method"] == "FACE"
    assert response.json["result"]["status"] == "ON_TIME"
    assert face(actors, session, event).status_code == 200
    assert face(actors, session).status_code == 409
    assert correction(actors, session, {"event_id": str(uuid4()), "status": "EXCUSED",
        "reason": "Synthetic review", "expected_version": 1}).status_code == 201
    assert face(actors, session, event).json["result"]["method"] == "MANUAL"
    assert face(actors, session).status_code == 409
    assert SessionResultEvent.query.count() == 2
    assert SessionResult.query.one().version == 2
    another = create(actors).json["session"]["session_id"]
    assert state(actors, another, "OPEN", 0).status_code == 200
    assert face(actors, another).status_code == 201
    assert SessionResult.query.count() == 2


def test_face_enforces_scope_state_roster_and_strict_payload(actors):
    session = create(actors).json["session"]["session_id"]
    assert face(actors, session).status_code == 409
    assert state(actors, session, "OPEN", 0).status_code == 200
    assert face(actors, session, role="other").status_code == 403
    assert face(actors, session, student="S2").status_code == 409
    base = {"event_id": str(uuid4()), "expected_session_version": 1}
    for patch in ({"method": "IRIS"}, {"status": "ON_TIME"}, {"expected_session_version": True},
                  {"event_id": "bad"}, {"timestamp": "2026-01-01"}):
        assert face(actors, session, {**base, **patch}).status_code == 422
    assert face(actors, session, {**base, "expected_session_version": 0}).status_code == 409
    assert state(actors, session, "CLOSED", 1).status_code == 200
    assert face(actors, session).status_code == 409
    assert state(actors, session, "OPEN", 2).status_code == 200
    assert face(actors, session).status_code == 409  # stale capture from first opening
    assert face(actors, session, {**base, "expected_session_version": 3}).status_code == 201
    assert correction(actors, session, {"event_id": base["event_id"], "status": "ON_TIME",
        "reason": "Local FACE success asserted by trusted teacher application",
        "expected_version": 0}).status_code == 409


def test_face_uses_server_window_and_reopening_does_not_extend_it(actors):
    for ago, duration, expected in [(30,120,409), (134,120,201), (150,120,409)]:
        start = datetime.utcnow() - timedelta(minutes=ago)
        data = payload(start)
        data["ends_at"] = (start + timedelta(minutes=duration)).isoformat() + "Z"
        session = create(actors, data).json["session"]["session_id"]
        assert state(actors, session, "OPEN", 0).status_code == 200
        response = face(actors, session)
        assert response.status_code == expected
        if expected == 201:
            assert response.json["result"]["status"] == "LATE"
        if ago == 150:
            assert state(actors, session, "CLOSED", 1).status_code == 200
            assert state(actors, session, "OPEN", 2).status_code == 200
            assert face(actors, session, {"event_id": str(uuid4()), "expected_session_version": 3}).status_code == 409
