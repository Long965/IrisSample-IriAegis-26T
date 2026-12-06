"""Authenticated HTTP job errors use safe messages, with mocked queue only."""
from types import SimpleNamespace

import pytest

from test_session_http_sqlite import actors


def fake_job(**overrides):
    fields = dict(id="synthetic-job", meta={"owner_admin_id": "teacher"},
                  created_at=None, ended_at=None, result=None,
                  exc_info="Traceback: synthetic-secret-marker sql parameters",
                  get_status=lambda **_: "failed")
    fields.update(overrides)
    return SimpleNamespace(**fields)


@pytest.mark.parametrize("prefix", ["", "/api/v1"])
def test_failed_job_does_not_expose_worker_traceback(actors, monkeypatch, prefix):
    from app import routes
    monkeypatch.setattr(routes, "_get_redis_conn", lambda: object())
    monkeypatch.setattr(routes.Job, "fetch", lambda *a, **k: fake_job())
    response = actors["client"].get(prefix + "/jobs/synthetic-job", headers=actors["teacher"])
    assert response.status_code == 200
    body = response.get_json()
    assert body["status"] == "failed"
    assert body["error"] and body["result"] is None
    assert "synthetic-secret-marker" not in response.get_data(as_text=True)
    assert "Traceback" not in response.get_data(as_text=True)


def test_queue_fetch_error_does_not_expose_exception(actors, monkeypatch):
    from app import routes
    monkeypatch.setattr(routes, "_get_redis_conn", lambda: object())

    def fail(*args, **kwargs):
        raise RuntimeError("synthetic-secret-marker internal connection details")

    monkeypatch.setattr(routes.Job, "fetch", fail)
    response = actors["client"].get("/jobs/synthetic-job", headers=actors["teacher"])
    assert response.status_code == 404
    assert response.get_json()["error"]["code"] == "JOB_FETCH_ERROR"
    assert "synthetic-secret-marker" not in response.get_data(as_text=True)


def test_job_owner_check_and_success_result_are_preserved(actors, monkeypatch):
    from app import routes
    monkeypatch.setattr(routes, "_get_redis_conn", lambda: object())
    monkeypatch.setattr(routes.Job, "fetch", lambda *a, **k: fake_job(
        result={"imported": 2, "skipped": 0}, get_status=lambda **_: "finished"))
    client = actors["client"]
    assert client.get("/jobs/synthetic-job", headers=actors["other"]).status_code == 404
    for role in ("teacher", "super"):
        response = client.get("/jobs/synthetic-job", headers=actors[role])
        assert response.status_code == 200
        assert response.get_json()["result"] == {"imported": 2, "skipped": 0}
        assert response.get_json()["error"] is None
