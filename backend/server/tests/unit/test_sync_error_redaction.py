"""Sync rejects DB failures without publishing SQL/parameters; SQLite only."""
import pytest
from sqlalchemy.exc import DataError, IntegrityError

from test_session_http_sqlite import actors


@pytest.mark.parametrize("prefix", ["", "/api/v1"])
@pytest.mark.parametrize("outbox", [False, True])
@pytest.mark.parametrize("failure", [IntegrityError, DataError])
def test_database_error_is_safe_and_batch_rolls_back(actors, monkeypatch, prefix, outbox, failure):
    from app.models import Student
    from app.repositories.sync_repository import SyncRepository

    original = SyncRepository._apply_fields

    def apply(table, obj, item, **kwargs):
        if item.get("student_id") == "REJECTED":
            raise failure("INSERT synthetic SQL", {"private": "synthetic-param-marker"},
                          Exception("synthetic-db-marker private constraint details"))
        return original(table, obj, item, **kwargs)

    monkeypatch.setattr(SyncRepository, "_apply_fields", staticmethod(apply))
    rows = [{"student_id": "SAFE", "full_name": "Synthetic"}, {"student_id": "REJECTED"}]
    if outbox:
        body = {"changes": [{"change_id": "change-" + str(i), "uuid": "row-" + str(i),
                             "table_name": "students", "operation": "INSERT", "payload": row}
                            for i, row in enumerate(rows)]}
    else:
        body = {"students": rows}
    response = actors["client"].post(prefix + "/sync/push", headers=actors["super"], json=body)
    assert response.status_code == (200 if outbox else 409 if failure is IntegrityError else 422)
    result = response.get_json()
    if outbox:
        assert result["success"] is False
        assert result["synced_change_ids"] == []
        assert result["failed_change_ids"] == ["change-0", "change-1"]
        assert result["error_message"]
    else:
        assert result["error"]["code"] == ("INTEGRITY_CONFLICT" if failure is IntegrityError
                                            else "VALIDATION_ERROR")
    text = response.get_data(as_text=True)
    assert "synthetic-db-marker" not in text
    assert "synthetic-param-marker" not in text
    assert "INSERT synthetic SQL" not in text
    assert Student.query.filter(Student.student_id.in_(["SAFE", "REJECTED"])).count() == 0


@pytest.mark.parametrize("outbox", [False, True])
def test_safe_semantic_validation_remains_actionable(actors, outbox):
    body = ({"changes": [{"change_id": "missing-id", "uuid": "missing-id",
                          "table_name": "students", "operation": "INSERT", "payload": {}}]}
            if outbox else {"students": [{}]})
    response = actors["client"].post("/sync/push", headers=actors["super"], json=body)
    assert response.status_code == (200 if outbox else 422)
    assert "student_id" in response.get_data(as_text=True)
