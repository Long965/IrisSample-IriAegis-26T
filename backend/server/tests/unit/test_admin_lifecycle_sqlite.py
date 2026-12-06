"""Staff lifecycle HTTP/transaction checks; SQLite does not prove PG locking."""
import secrets
import pytest

from test_session_http_sqlite import actors  # noqa: F401


def change(actors, target, active, actor="super", **extra):
    return actors["client"].post("/api/v1/admins/" + target + "/status",
        headers=actors[actor], json={"is_active": active, "reason": "Account lifecycle review", **extra})


def test_disable_reenable_does_not_revive_access_refresh_or_reset(actors, monkeypatch):
    from app import db
    from app.auth import create_admin_token, hash_password
    from app.models import Admin, AdminLifecycleEvent
    from app import routes
    monkeypatch.setattr(routes, "_rate_limited", lambda *args: False)
    monkeypatch.setattr(routes, "_is_rate_limited", lambda *args: False)
    monkeypatch.setattr(routes, "_clear_login_limit", lambda *args: None)
    teacher = db.session.get(Admin, "teacher")
    password = secrets.token_urlsafe(20)
    teacher.password = hash_password(password)
    teacher.reset_token = "synthetic-reset-digest"
    teacher.expire_at = 9999999999999
    db.session.commit()
    access = {"Authorization": "Bearer " + create_admin_token(teacher)}
    refresh = create_admin_token(teacher, "refresh")
    assert change(actors, "teacher", False).status_code == 200
    assert teacher.is_active is False
    assert teacher.auth_version == 1
    assert teacher.reset_token is None and teacher.expire_at is None
    client = actors["client"]
    assert client.get("/api/v1/admins", headers=access).status_code == 401
    assert client.post("/api/v1/auth/refresh", json={"refresh_token": refresh}).status_code == 401
    assert client.post("/api/v1/auth/login", json={"email": teacher.email, "password": password}).status_code == 401
    assert change(actors, "teacher", True).status_code == 200
    assert teacher.auth_version == 2
    assert client.get("/api/v1/admins", headers=access).status_code == 401
    assert client.post("/api/v1/auth/refresh", json={"refresh_token": refresh}).status_code == 401
    assert client.post("/api/v1/auth/login", json={"email": teacher.email, "password": password}).status_code == 200
    events = AdminLifecycleEvent.query.order_by(AdminLifecycleEvent.occurred_at).all()
    assert [(e.actor_id, e.target_id, e.is_active) for e in events] == [
        ("super", "teacher", False), ("super", "teacher", True)]
    assert all(e.request_id and e.reason == "Account lifecycle review" for e in events)
    assert "auth_version" not in teacher.to_dict()


def test_only_super_can_change_status_and_last_active_super_is_preserved(actors):
    from app import db
    from app.models import Admin, AdminLifecycleEvent
    assert change(actors, "other", False, actor="teacher").status_code == 403
    assert change(actors, "super", False).status_code == 409
    assert db.session.get(Admin, "super").is_active is True
    assert AdminLifecycleEvent.query.count() == 0
    other = db.session.get(Admin, "other")
    other.role = "SUPER_ADMIN"
    db.session.commit()
    assert change(actors, "other", False).status_code == 200
    # A disabled super admin cannot satisfy the last-active-super invariant.
    assert change(actors, "super", False).status_code == 409


def test_status_payload_strict_noop_and_missing_target(actors):
    from app.models import AdminLifecycleEvent
    for extra in ({"is_active": "false"}, {"reason": " "}, {"reason": "x" * 501},
                  {"reason": "line\nbreak"}, {"password": "forbidden"}):
        assert change(actors, "teacher", False, **extra).status_code == 422
    assert change(actors, "missing", False).status_code == 404
    assert change(actors, "teacher", True).status_code == 200
    assert AdminLifecycleEvent.query.count() == 0


def test_disabled_account_stays_in_directory_with_explicit_status(actors):
    assert change(actors, "teacher", False).status_code == 200
    data = actors["client"].get("/api/v1/admins?q=teacher", headers=actors["super"]).json
    assert data["total"] == 1
    assert data["items"][0]["is_active"] is False


def test_sync_cannot_override_status_or_revocation_and_last_super_guard_counts_active(actors):
    import pytest
    from app import db
    from app.models import Admin
    from app.authorization import authorize_sync_push, canonical_sync_payload, guard_admin_lifecycle
    actor = db.session.get(Admin, "super")
    for field, value in (("is_active", False), ("auth_version", 0)):
        payload = canonical_sync_payload({"changes": {"admin": [{"admin_id": "teacher", field: value}]}})
        with pytest.raises(PermissionError):
            authorize_sync_push(payload, actor)
        db.session.rollback()
    other = db.session.get(Admin, "other")
    other.role = "SUPER_ADMIN"
    other.is_active = False
    db.session.commit()
    with pytest.raises(PermissionError):
        guard_admin_lifecycle(actor, {"role": "ADMIN"}, None)


@pytest.mark.parametrize("outbox", [False, True])
def test_sync_delete_restore_never_revives_old_sessions(actors, monkeypatch, outbox):
    from datetime import datetime, timedelta
    from app import db
    from app.auth import create_admin_token
    from app.models import Admin
    from app.repositories.sync_repository import SyncRepository
    monkeypatch.setattr(SyncRepository, "get_latest_seq", staticmethod(lambda: 1))
    teacher = db.session.get(Admin, "teacher")
    actor = db.session.get(Admin, "super")
    old_access = {"Authorization": "Bearer " + create_admin_token(teacher)}
    old_refresh = create_admin_token(teacher, "refresh")
    teacher.reset_token = "synthetic-reset-digest"
    teacher.expire_at = 9999999999999
    db.session.commit()
    stamp = datetime.utcnow() + timedelta(seconds=1)

    def sync(deleted, offset):
        item = {"admin_id": teacher.admin_id, "deleted_at": deleted,
                "updated_at": (stamp + timedelta(seconds=offset)).isoformat()}
        if outbox:
            payload = {"changes": [{"table_name": "admin", "uuid": teacher.uuid,
                       "operation": "DELETE" if deleted else "UPDATE", "payload": item}]}
        else:
            payload = {"changes": {"admin": [item]}}
        SyncRepository.push_changes(payload, actor=actor)

    sync(stamp.isoformat(), 0)
    assert teacher.reset_token is None and teacher.expire_at is None
    assert teacher.auth_version == 1
    assert actors["client"].get("/api/v1/admins", headers=old_access).status_code == 401
    # Repeated deletion is not another lifecycle transition.
    sync(stamp.isoformat(), 1)
    assert teacher.auth_version == 1
    sync(None, 2)
    assert teacher.deleted_at is None and teacher.auth_version == 2
    assert actors["client"].get("/api/v1/admins", headers=old_access).status_code == 401
    assert actors["client"].post("/api/v1/auth/refresh", json={"refresh_token": old_refresh}).status_code == 401
    fresh = {"Authorization": "Bearer " + create_admin_token(teacher)}
    assert actors["client"].get("/api/v1/admins", headers=fresh).status_code == 200
