"""Assignment sync regressions on isolated SQLite, not PostgreSQL lock evidence."""
from datetime import datetime, timedelta

import pytest

from test_session_http_sqlite import actors


def push_assignment(outbox, target, actor, monkeypatch, **fields):
    from app import db
    from app.models import Subject
    from app.repositories.sync_repository import SyncRepository
    monkeypatch.setattr(SyncRepository, "get_latest_seq", staticmethod(lambda: 1))
    subject = db.session.get(Subject, "OWN")
    item = {"subject_id": "OWN", "instructor_id": target,
            "updated_at": (datetime.utcnow() + timedelta(seconds=10)).isoformat(), **fields}
    changes = ([{"table_name": "subjects", "uuid": subject.uuid,
                 "operation": "UPDATE", "payload": item}] if outbox else {"subjects": [item]})
    return SyncRepository.push_changes({"changes": changes}, actor=actor)


@pytest.mark.parametrize("outbox", [False, True])
@pytest.mark.parametrize("state", ["disabled", "deleted", "wrong_role", "missing"])
def test_assignment_rejects_unavailable_staff(actors, monkeypatch, outbox, state):
    from app import db
    from app.models import Admin, Subject
    other = db.session.get(Admin, "other")
    if state == "disabled":
        other.is_active = False
    elif state == "deleted":
        other.deleted_at = datetime.utcnow()
    elif state == "wrong_role":
        other.role = "STUDENT"
    db.session.commit()
    actor = db.session.get(Admin, "super")
    target = "missing" if state == "missing" else "other"
    if outbox:
        result = push_assignment(outbox, target, actor, monkeypatch, subject_name="Changed")
        assert result["success"] is False
        assert result["applied"]["subjects"] == 0
    else:
        with pytest.raises(ValueError, match="instructor"):
            push_assignment(outbox, target, actor, monkeypatch, subject_name="Changed")
        db.session.rollback()
    subject = db.session.get(Subject, "OWN")
    assert subject.instructor_id == "teacher"
    assert subject.subject_name == "Owned"


@pytest.mark.parametrize("outbox", [False, True])
def test_transfer_and_unassign_keep_existing_scope_rules(actors, monkeypatch, outbox):
    from app import db
    from app.models import Admin, Subject
    actor = db.session.get(Admin, "super")
    assert push_assignment(outbox, "other", actor, monkeypatch)["applied"]["subjects"] == 1
    assert db.session.get(Subject, "OWN").instructor_id == "other"
    with pytest.raises(PermissionError):
        push_assignment(outbox, "teacher", db.session.get(Admin, "teacher"), monkeypatch)
    db.session.rollback()
    assert push_assignment(outbox, None, db.session.get(Admin, "super"), monkeypatch)["applied"]["subjects"] == 1
    assert db.session.get(Subject, "OWN").instructor_id is None


@pytest.mark.parametrize("outbox", [False, True])
def test_edit_preserves_historical_assignment_to_disabled_staff(actors, monkeypatch, outbox):
    from app import db
    from app.models import Admin, Subject
    db.session.get(Admin, "teacher").is_active = False
    db.session.commit()
    result = push_assignment(outbox, "teacher", db.session.get(Admin, "super"), monkeypatch,
                             subject_name="Renamed")
    assert result["applied"]["subjects"] == 1
    assert db.session.get(Subject, "OWN").subject_name == "Renamed"


@pytest.mark.parametrize("outbox", [False, True])
@pytest.mark.parametrize("target", [[], {}, 1, ""])
def test_assignment_id_validation(actors, monkeypatch, outbox, target):
    from app import db
    from app.models import Admin
    with pytest.raises(ValueError, match="instructor"):
        push_assignment(outbox, target, db.session.get(Admin, "super"), monkeypatch)


@pytest.mark.parametrize("outbox", [False, True])
def test_assignment_can_use_staff_created_in_same_batch(actors, monkeypatch, outbox):
    import secrets
    from uuid import uuid4
    from app import db
    from app.models import Admin, Subject
    from app.repositories.sync_repository import SyncRepository
    monkeypatch.setattr(SyncRepository, "get_latest_seq", staticmethod(lambda: 1))
    staff = {"admin_id": "new-staff", "email": "new@example.invalid", "full_name": "New staff",
             "role": "ADMIN", "password": secrets.token_urlsafe(24), "uuid": str(uuid4())}
    course = {"subject_id": "NEW", "subject_name": "New course", "instructor_id": "new-staff",
              "uuid": str(uuid4())}
    changes = ([{"table_name": table, "uuid": item["uuid"], "operation": "INSERT", "payload": item}
                for table, item in (("subjects", course), ("admin", staff))] if outbox
               else {"subjects": [course], "admin": [staff]})
    result = SyncRepository.push_changes({"changes": changes}, actor=db.session.get(Admin, "super"))
    assert result["applied"]["subjects"] == 1
    assert result["applied"]["admin"] == 1
    assert db.session.get(Subject, "NEW").instructor_id == "new-staff"
