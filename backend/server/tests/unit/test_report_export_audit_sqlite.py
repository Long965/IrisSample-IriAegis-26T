"""Report preparation audit, not proof that the client saved an export."""
import pytest

from test_session_http_sqlite import actors  # noqa: F401

URL = "/api/v1/subjects/OWN/session-report"


def test_only_valid_authorized_csv_preparation_is_audited(actors):
    from app.models import AuditEvent
    client = actors["client"]
    assert client.get(URL, headers=actors["teacher"]).status_code == 200
    assert client.get(URL + ".csv", headers=actors["other"]).status_code == 403
    assert client.get(URL + ".csv", headers=actors["teacher"],
                      query_string={"date_from": "bad"}).status_code == 422
    assert client.get(URL + ".csv", headers=actors["teacher"],
                      query_string={"session_id": "missing"}).status_code == 422
    assert client.get(URL + ".csv", headers=actors["teacher"],
                      query_string={"session_id": "00000000-0000-4000-8000-000000000001"}).status_code == 404
    assert AuditEvent.query.count() == 0
    response = client.get(URL + ".csv", headers=actors["teacher"],
                          query_string={"student_id": "S1"})
    assert response.status_code == 200
    assert response.headers["Cache-Control"] == "no-store"
    row = AuditEvent.query.one()
    assert (row.actor_type, row.actor_id, row.action, row.target_type, row.target_id, row.result) == (
        "ADMIN", "teacher", "SESSION_REPORT_CSV_PREPARE", "SUBJECT", "OWN", "SUCCESS")
    assert row.request_id and row.occurred_at
    assert client.get(URL + ".csv", headers=actors["super"]).status_code == 200
    assert AuditEvent.query.count() == 2
    assert AuditEvent.query.filter_by(actor_id="super").count() == 1


def test_commit_failure_does_not_deliver_csv_or_leave_success_audit(actors, monkeypatch):
    from app import db
    from app.models import AuditEvent
    def fail_commit():
        db.session.flush()
        raise RuntimeError("Synthetic export commit interruption")
    monkeypatch.setattr(db.session, "commit", fail_commit)
    with pytest.raises(RuntimeError, match="Synthetic export commit interruption"):
        actors["client"].get(URL + ".csv", headers=actors["teacher"])
    db.session.rollback()
    assert AuditEvent.query.count() == 0
