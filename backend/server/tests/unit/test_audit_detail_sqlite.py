"""Explicit immutable history projection; isolated SQLite, no device operations."""
from datetime import datetime
from uuid import uuid4

import pytest

from test_session_http_sqlite import actors  # noqa: F401
from test_attendance_sessions import create, state
from test_session_results import correction
from test_session_face import face
from test_admin_lifecycle_sqlite import change
from test_student_sessions_sqlite import student_headers

URL = "/api/v1/audit-events/"


def test_detail_resolves_each_supported_history_without_profile_payloads(actors):
    from app.models import AuditEvent
    sid = create(actors).json["session"]["session_id"]
    assert state(actors, sid, "OPEN", 0).status_code == 200
    assert face(actors, sid).status_code == 201
    assert correction(actors, sid, {"event_id": str(uuid4()), "status": "EXCUSED", "reason": "Synthetic review",
                                  "expected_version": 1}).status_code == 201
    assert state(actors, sid, "CLOSED", 1).status_code == 200
    assert state(actors, sid, "OPEN", 2).status_code == 200
    assert change(actors, "other", False).status_code == 200
    assert change(actors, "other", True).status_code == 200
    rows = AuditEvent.query.all()
    assert len(rows) == 8
    for row in rows:
        response = actors["client"].get(URL + row.event_id, headers=actors["super"])
        assert response.status_code == 200
        assert response.headers["Cache-Control"] == "no-store"
        data = response.json
        assert data["event"]["event_id"] == row.event_id
        detail = data["detail"]
        if row.action == "SESSION_CREATE":
            assert detail is None
        elif row.target_type == "SESSION_STATE_EVENT":
            assert set(detail) == {"session_id", "from_state", "to_state", "version"}
            assert detail["session_id"] == sid
        elif row.target_type == "SESSION_RESULT_EVENT":
            assert set(detail) == {"session_id", "student_id", "reason", "before_status",
                                   "before_method", "after_status", "after_method", "version"}
            assert detail["session_id"] == sid and detail["student_id"] == "S1"
            if row.action == "SESSION_RESULT_CORRECT":
                assert detail["reason"] == "Synthetic review"
                assert detail["before_method"] == "FACE" and detail["after_method"] == "MANUAL"
        else:
            assert set(detail) == {"admin_id", "is_active", "reason"}
            assert detail["admin_id"] == "other"
    directory = actors["client"].get(URL[:-1], headers=actors["super"])
    assert directory.headers["Cache-Control"] == "no-store"
    assert "Synthetic review" not in directory.get_data(as_text=True)


@pytest.mark.parametrize("mismatch", ["actor", "request", "action", "type", "result", "missing"])
def test_unmatched_history_never_exposes_reason(actors, mismatch):
    from app import db
    from app.models import AuditEvent
    assert change(actors, "other", False).status_code == 200
    row = AuditEvent.query.one()
    if mismatch == "actor":
        row.actor_id = "teacher"
    elif mismatch == "request":
        row.request_id = "unrelated-request"
    elif mismatch == "action":
        row.action = "ADMIN_ENABLE"
    elif mismatch == "type":
        row.target_type = "ADMIN"
    elif mismatch == "result":
        row.result = "REJECTED"
    else:
        row.target_id = "missing-history"
    db.session.commit()
    response = actors["client"].get(URL + row.event_id, headers=actors["super"])
    assert response.status_code == 200 and response.json["detail"] is None
    assert "Account lifecycle review" not in response.get_data(as_text=True)


def test_detail_rejects_unauthorized_and_revoked_sessions_before_lookup(actors):
    from app import db
    from app.models import Admin, StudentAccount
    client = actors["client"]
    response = client.get(URL + "missing")
    assert response.status_code == 401
    response = client.get(URL + "missing", headers=actors["teacher"])
    assert response.status_code == 403
    student = student_headers()
    response = client.get(URL + "missing", headers=student)
    assert response.status_code == 403
    StudentAccount.query.first().deleted_at = datetime.utcnow()
    db.session.commit()
    response = client.get(URL + "missing", headers=student)
    assert response.status_code == 401
    response = client.get(URL + "missing", headers=actors["super"])
    assert response.status_code == 404
    response = client.get(URL + "missing?include=all", headers=actors["super"])
    assert response.status_code == 422
    db.session.get(Admin, "super").is_active = False
    db.session.commit()
    response = client.get(URL + "missing", headers=actors["super"])
    assert response.status_code == 401
