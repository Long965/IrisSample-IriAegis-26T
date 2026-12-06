"""Atomic session/staff audit linkage; SQLite is not PG concurrency evidence."""
from uuid import UUID, uuid4

import pytest

from test_session_http_sqlite import actors  # noqa: F401
from test_attendance_sessions import create, payload, state
from test_session_results import correction
from test_session_face import face
from test_admin_lifecycle_sqlite import change


def test_session_audit_links_history_without_duplicate_retries_or_payloads(actors):
    from app import db
    from app.models import AuditEvent, SessionStateEvent, SessionResultEvent
    data = payload()
    sid = create(actors, data).json["session"]["session_id"]
    assert create(actors, data).status_code == 200
    assert state(actors, sid, "OPEN", 0).status_code == 200
    assert state(actors, sid, "OPEN", 0).status_code == 200
    event = {"event_id": str(uuid4()), "expected_session_version": 1}
    assert face(actors, sid, event).status_code == 201
    assert face(actors, sid, event).status_code == 200
    assert face(actors, sid).status_code == 409
    edit = {"event_id": str(uuid4()), "status": "EXCUSED",
            "reason": "Synthetic private reason", "expected_version": 1}
    assert correction(actors, sid, edit).status_code == 201
    assert correction(actors, sid, edit).status_code == 200
    assert correction(actors, sid, {**edit, "reason": "Conflicting"}).status_code == 409
    assert state(actors, sid, "CLOSED", 1).status_code == 200
    assert state(actors, sid, "OPEN", 2).status_code == 200
    rows = AuditEvent.query.all()
    assert len(rows) == 6
    assert {r.action for r in rows} == {"SESSION_CREATE", "SESSION_OPEN", "SESSION_CLOSED",
        "SESSION_REOPEN", "SESSION_FACE_ASSERT", "SESSION_RESULT_CORRECT"}
    assert len({r.request_id for r in rows}) == 6
    for row in rows:
        assert row.actor_type == "ADMIN" and row.actor_id == "teacher"
        assert row.result == "SUCCESS" and row.occurred_at is not None
        assert UUID(row.request_id).version == 4
        if row.target_type == "SESSION_STATE_EVENT":
            assert db.session.get(SessionStateEvent, row.target_id).session_id == sid
        elif row.target_type == "SESSION_RESULT_EVENT":
            assert db.session.get(SessionResultEvent, row.target_id).session_id == sid
        else:
            assert row.target_type == "SESSION" and row.target_id == sid
    response = actors["client"].get("/api/v1/audit-events", headers=actors["super"])
    assert response.status_code == 200 and response.json["total"] == 6
    text = response.get_data(as_text=True)
    assert "Synthetic private reason" not in text and "Synthetic session" not in text


def test_staff_status_audit_links_reason_history_and_shared_request(actors):
    from app import db
    from app.models import AuditEvent, AdminLifecycleEvent
    assert change(actors, "teacher", False).status_code == 200
    assert change(actors, "teacher", False).status_code == 200
    assert change(actors, "teacher", True).status_code == 200
    rows = AuditEvent.query.all()
    assert len(rows) == 2
    assert {r.action for r in rows} == {"ADMIN_DISABLE", "ADMIN_ENABLE"}
    for row in rows:
        assert row.target_type == "ADMIN_LIFECYCLE_EVENT"
        history = db.session.get(AdminLifecycleEvent, row.target_id)
        assert history.target_id == "teacher" and history.actor_id == row.actor_id == "super"
        assert history.request_id == row.request_id
        assert history.reason == "Account lifecycle review"


@pytest.mark.parametrize("operation", ["create", "state", "correction", "face", "staff"])
def test_failed_transaction_discards_mutation_history_and_success_audit(actors, monkeypatch, operation):
    from app import db
    from app.models import (Admin, AdminLifecycleEvent, AttendanceSession, AuditEvent,
                            SessionResult, SessionResultEvent, SessionStateEvent)
    sid = create(actors).json["session"]["session_id"]
    assert state(actors, sid, "OPEN", 0).status_code == 200
    models = [AttendanceSession, AuditEvent, SessionStateEvent, SessionResult, SessionResultEvent,
              AdminLifecycleEvent]
    before = [model.query.count() for model in models]
    def fail_commit():
        # Flush first to prove transactional rollback, including audit inserts.
        db.session.flush()
        raise RuntimeError("Synthetic commit interruption")
    monkeypatch.setattr(db.session, "commit", fail_commit)
    with pytest.raises(RuntimeError, match="Synthetic commit interruption"):
        if operation == "create":
            create(actors)
        elif operation == "state":
            state(actors, sid, "CLOSED", 1)
        elif operation == "correction":
            correction(actors, sid)
        elif operation == "face":
            face(actors, sid)
        else:
            change(actors, "teacher", False)
    db.session.rollback()
    assert [model.query.count() for model in models] == before
    assert db.session.get(AttendanceSession, sid).state == "OPEN"
    assert db.session.get(Admin, "teacher").is_active is True
