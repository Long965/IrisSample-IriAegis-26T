"""Committed sync audit metadata, with no PostgreSQL concurrency claim."""
from datetime import datetime, timedelta
from uuid import UUID, uuid4

import pytest

from test_session_http_sqlite import actors


def push(rows, outbox, monkeypatch):
    from app import db
    from app.models import Admin
    from app.repositories.sync_repository import SyncRepository
    monkeypatch.setattr(SyncRepository, "get_latest_seq", staticmethod(lambda: 1))
    changes = ([{"table_name": table, "uuid": item["uuid"],
                 "operation": "DELETE" if item.get("deleted_at") else "UPSERT", "payload": item}
                for table, item in rows] if outbox else {})
    if not outbox:
        for table, item in rows:
            changes.setdefault(table, []).append(item)
    return SyncRepository.push_changes({"changes": changes}, actor=db.session.get(Admin, "super"))


@pytest.mark.parametrize("outbox", [False, True])
def test_sync_crud_audit_identifiers_correlation_and_stale_skip(actors, monkeypatch, outbox):
    from app import db
    from app.models import AuditEvent, Student
    when = datetime.utcnow() + timedelta(seconds=10)
    first_id, second_id = str(uuid4()), str(uuid4())
    rows = [("students", {"uuid": uid, "student_id": sid,
                         "full_name": "Synthetic profile", "updated_at": when.isoformat()})
            for uid, sid in [(first_id, "AUDIT1"), (second_id, "AUDIT2")]]
    result = push(rows, outbox, monkeypatch)
    assert result["applied"]["students"] == 2
    events = AuditEvent.query.all()
    assert len(events) == 2
    assert len({event.request_id for event in events}) == 1
    assert {event.target_id for event in events} == {first_id, second_id}
    assert all(event.action == "SYNC_CREATE" and event.actor_type == "ADMIN"
               and event.actor_id == "super" and event.target_type == "STUDENTS"
               and event.result == "SUCCESS" and event.occurred_at is not None for event in events)
    assert UUID(events[0].request_id).version == 4
    original_request = events[0].request_id
    item = dict(rows[0][1], full_name="Changed synthetic profile",
                updated_at=(when + timedelta(seconds=1)).isoformat())
    assert push([("students", item)], outbox, monkeypatch)["applied"]["students"] == 1
    updated = AuditEvent.query.filter_by(action="SYNC_UPDATE").one()
    assert updated.target_id == first_id and updated.request_id != original_request
    assert push([rows[0]], outbox, monkeypatch)["skipped"]["students"] == 1
    assert AuditEvent.query.count() == 3
    item.update(deleted_at=(when + timedelta(seconds=2)).isoformat(),
                updated_at=(when + timedelta(seconds=2)).isoformat())
    assert push([("students", item)], outbox, monkeypatch)["applied"]["students"] == 1
    assert AuditEvent.query.filter_by(action="SYNC_DELETE").one().target_id == first_id
    assert db.session.get(Student, "AUDIT1").deleted_at is not None
    assert AuditEvent.query.count() == 4
    # An allowlist prevents adding sync payloads to the stored audit by accident.
    assert set(AuditEvent.__table__.columns.keys()) == {
        "event_id", "request_id", "actor_type", "actor_id", "action", "target_type",
        "target_id", "result", "occurred_at"}


@pytest.mark.parametrize("outbox", [False, True])
def test_rejected_batch_rolls_back_success_audit_with_data(actors, monkeypatch, outbox):
    from app import db
    from app.models import AuditEvent, Subject
    when = (datetime.utcnow() + timedelta(seconds=10)).isoformat()
    rows = [("subjects", {"uuid": db.session.get(Subject, sid).uuid, "subject_id": sid,
                          "subject_name": "Changed", "updated_at": when, **fields})
            for sid, fields in [("OWN", {}), ("OTHER", {"instructor_id": "missing"})]]
    if outbox:
        result = push(rows, outbox, monkeypatch)
        assert result["success"] is False
        assert result["applied"]["subjects"] == 0
    else:
        with pytest.raises(ValueError, match="instructor"):
            push(rows, outbox, monkeypatch)
        db.session.rollback()
    assert db.session.get(Subject, "OWN").subject_name == "Owned"
    assert AuditEvent.query.count() == 0
