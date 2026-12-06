"""Synthetic metadata reader checks; SQLite is not PostgreSQL concurrency proof."""
from datetime import datetime

import pytest

from test_session_http_sqlite import actors  # noqa: F401
from test_student_sessions_sqlite import student_headers

URL = "/api/v1/audit-events"


def seed():
    from app import db
    from app.models import AuditEvent
    for event_id, when, actor, result in (
            ("a", datetime(2026, 12, 3, 23, 59, 59), "other", "REJECTED"),
            ("b", datetime(2026, 12, 4), "super", "SUCCESS"),
            ("c", datetime(2026, 12, 4), "super", "SUCCESS"),
            ("d", datetime(2026, 12, 5), "other", "SUCCESS")):
        db.session.add(AuditEvent(event_id=event_id, request_id="batch-" + actor,
            actor_type="ADMIN", actor_id=actor, action="CSV_IMPORT", target_type="STUDENTS",
            target_id="synthetic-target", result=result, occurred_at=when))
    db.session.commit()


def test_metadata_pagination_filters_and_utc_boundaries(actors):
    seed()
    client = actors["client"]
    def read(**query):
        response = client.get(URL, headers=actors["super"], query_string=query)
        assert response.status_code == 200
        return response.json
    first = read(limit=2)
    assert [row["event_id"] for row in first["items"]] == ["d", "c"]
    assert (first["total"], first["count"], first["offset"], first["limit"], first["has_more"]) == (4, 2, 0, 2, True)
    second = read(limit=2, offset=2)
    assert [row["event_id"] for row in second["items"]] == ["b", "a"]
    assert not second["has_more"]
    assert read(offset=99)["items"] == []
    daily = read(date_from="2026-12-04", date_to="2026-12-04")
    assert [row["event_id"] for row in daily["items"]] == ["c", "b"]
    assert daily["items"][0]["occurred_at"] == "2026-12-04T00:00:00Z"
    assert set(first["items"][0]) == {"event_id", "request_id", "actor_type", "actor_id",
        "action", "target_type", "target_id", "result", "occurred_at"}
    for key, value, total in (("actor_type", "ADMIN", 4), ("actor_id", "super", 2),
            ("action", "CSV_IMPORT", 4), ("target_type", "STUDENTS", 4),
            ("target_id", "synthetic-target", 4), ("result", "REJECTED", 1),
            ("request_id", "batch-super", 2), ("actor_id", "%", 0)):
        assert read(**{key: value})["total"] == total
    assert read(actor_id="super", result="REJECTED")["total"] == 0


@pytest.mark.parametrize("query", ["unknown=x", "limit=0", "limit=101", "limit=no", "limit=1.0",
    "offset=-1", "offset=2147483648", "offset=999999999999999999", "limit=1&limit=2",
    "actor_id=a&actor_id=b", "actor_id=", "action=a%00b", "request_id=" + "x" * 37,
    "date_from=20261204", "date_to=2026-13-01", "date_to=9999-12-31",
    "date_from=2026-12-05&date_to=2026-12-04"])
def test_invalid_filters(actors, query):
    response = actors["client"].get(URL + "?" + query, headers=actors["super"])
    assert response.status_code == 422


def test_only_current_super_admin_can_read(actors):
    from app import db
    from app.models import Admin, StudentAccount
    client = actors["client"]
    assert client.get(URL).status_code == 401
    response = client.get(URL, headers=actors["teacher"])
    assert response.status_code == 403
    student = student_headers()
    response = client.get(URL, headers=student)
    assert response.status_code == 403
    StudentAccount.query.first().deleted_at = datetime.utcnow()
    db.session.commit()
    response = client.get(URL, headers=student)
    assert response.status_code == 401
    db.session.get(Admin, "super").is_active = False
    db.session.commit()
    response = client.get(URL, headers=actors["super"])
    assert response.status_code == 401
