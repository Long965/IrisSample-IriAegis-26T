"""Exercise Android's subject -> recipients -> report -> job flow on a test DB."""
import os
import re
from pathlib import Path
from uuid import uuid4

import pytest
import yaml
from sqlalchemy.engine import make_url

from app import create_app, db, routes
from app.models import Admin, Subject, Student, CheckinHistory, EmailRecipient
from app.auth import create_jwt_token
from app import reports


def test_published_contract_matches_flask_and_android(monkeypatch):
    monkeypatch.setenv("DATABASE_URL", "sqlite://")
    monkeypatch.setenv("SECRET_KEY", "contract-test")
    app = create_app()
    server = Path(__file__).resolve().parents[1]
    spec = yaml.safe_load((server / "app/openapi.yml").read_text())
    published = server.parent / "docs/openapi.yml"
    if published.is_file():
        assert spec == yaml.safe_load(published.read_text())
    assert spec == app.test_client().get("/openapi.json").get_json()
    operations = {(path, method.upper()) for path, entry in spec["paths"].items()
                  for method in entry if method != "parameters"}
    registered = {(re.sub(r"<(?:\w+:)?(\w+)>", r"{\1}", rule.rule[7:]), method)
                  for rule in app.url_map.iter_rules() if rule.endpoint.startswith("api_v1.")
                  for method in rule.methods - {"HEAD", "OPTIONS"}}
    assert operations == registered
    android = server.parent.parent / "app/src/main/java/com/iritech/irissample"
    if not android.is_dir():  # The standalone backend container only mounts /app and /docs.
        return
    # These two multipart operations are hosted by Project_HKDN, not the bundled Flask server.
    remote = yaml.safe_load(Path(__file__).with_name("project_hkdn_face.yml").read_text())
    remote_calls = {(path, verb.upper()) for path, entry in remote.items() for verb in entry}
    seen_remote = set()
    for file in ["sync/api/SyncApiService.java", "auth/AuthApi.java", "network/ApiService.java"]:
        calls = re.findall(r'@(?:retrofit2\.http\.)?(GET|PUT|POST|DELETE)\("([^"]+)"', (android / file).read_text())
        assert calls
        for method, url in calls:
            path = "/" + url.removeprefix("api/v1/").split("?")[0]
            if (path, method) in remote_calls:
                declaration = (android / file).read_text().split('@' + method + '("' + url + '")', 1)[1].split(";", 1)[0]
                assert "MultipartBody.Part" in declaration
                for field in remote[path][method.lower()]["multipart/form-data"]:
                    if field != "image":
                        assert f'Part("{field}")' in declaration
                seen_remote.add((path, method))
            else:
                assert (path, method) in operations
    assert seen_remote == remote_calls


@pytest.fixture
def report_data(monkeypatch):
    url = os.getenv("TEST_DATABASE_URL")
    if not url or "test" not in (make_url(url).database or "").lower():
        pytest.skip("Requires a migrated test database")
    monkeypatch.setenv("DATABASE_URL", url)
    monkeypatch.setenv("SECRET_KEY", "report-test")
    app = create_app()
    sid = "report-" + uuid4().hex
    with app.app_context():
        for role in ("ADMIN", "SUPER_ADMIN"):
            db.session.add(Admin(admin_id=sid + role, role=role, full_name="QA",
                                 email=sid + role + "@example.invalid", password="test-only"))
        db.session.add_all([Subject(subject_id=sid, subject_name="CSV"),
                            Student(student_id=sid, full_name="CSV")])
        db.session.flush()
        for day in ["2026-12-10", "11/12/2026", "2026-12-12"]:
            db.session.add(CheckinHistory(subject_id=sid, student_id=sid,
                                          checkin_date=day, checkin_time="08:30:00"))
        db.session.commit()
        try:
            def token(role):
                actor = db.session.get(Admin, sid + role)
                return {"Authorization": "Bearer " + create_jwt_token(actor.admin_id, actor.email, actor.role)}
            yield app.test_client(), sid, token("SUPER_ADMIN"), token("ADMIN")
        finally:
            db.session.rollback()
            for model in (EmailRecipient, CheckinHistory, Subject):
                model.query.filter_by(subject_id=sid).delete()
            Student.query.filter_by(student_id=sid).delete()
            Admin.query.filter(Admin.admin_id.in_([sid + "ADMIN", sid + "SUPER_ADMIN"])).delete()
            db.session.commit()


def test_recipients_and_access(report_data):
    client, sid, admin, teacher = report_data
    url = f"/api/v1/subjects/{sid}/email-recipients"
    body = {"email_address": "QA@example.invalid", "recipient_name": "QA"}
    assert client.get(url).status_code == 401
    assert client.post(url, headers=teacher, json=body).status_code == 403
    assert client.post(url, headers=admin, json={"email_address": "bad"}).status_code == 422
    saved = client.post(url, headers=admin, json=body)
    assert saved.status_code == 201
    assert client.post(url, headers=admin, json=body).status_code == 409
    item = url + "/" + str(saved.json["email_id"])
    assert client.put(item, headers=admin, json={"is_selected": False}).json["is_selected"] is False
    assert client.get(url, headers=admin).json["items"][0]["seq"] > saved.json["seq"]
    assert client.delete(item, headers=admin).status_code == 204
    assert client.get(url, headers=admin).json["total"] == 0
    assert client.post(url, headers=admin, json=body).status_code == 201


def test_job_selection_and_date_filter(report_data, monkeypatch):
    from unittest.mock import MagicMock
    client, sid, admin, teacher = report_data
    base = f"/api/v1/subjects/{sid}/"
    send = base + "send-report"
    assert client.post(send, headers=teacher, json={}).status_code == 403
    assert client.post(send, headers=admin, json={}).json["error"]["code"] == "NO_RECIPIENTS"
    for selected in (True, False):
        assert client.post(base + "email-recipients", headers=admin, json={
            "email_address": f"qa{int(selected)}@example.invalid", "is_selected": selected
        }).status_code == 201
    assert client.post(send, headers=admin, json={"date_to": "bad"}).status_code == 422
    monkeypatch.setattr(routes, "_reset_smtp_config", lambda: ("qa", "test", "qa@example.invalid"))
    queue = MagicMock()
    queue.return_value.enqueue.return_value.id = "qa-job"
    monkeypatch.setattr(routes, "Queue", queue)
    smtp = MagicMock()
    transport = smtp.return_value.__enter__.return_value
    transport.send_message.return_value = {}
    monkeypatch.setattr(reports.smtplib, "SMTP", smtp)
    stale = client.post(send, headers=admin, json={"expected_recipients": ["wrong@example.invalid"]})
    assert stale.status_code == 409
    queue.return_value.enqueue.assert_not_called()
    reply = client.post(send, headers=admin, json={"date_from": "2026-12-11", "date_to": "2026-12-11",
                                                  "expected_recipients": ["qa1@example.invalid"]})
    assert reply.status_code == 202 and reply.json["job_id"] == "qa-job"
    task, *args = queue.return_value.enqueue.call_args.args
    assert task(*args)["sent"]
    message = transport.send_message.call_args.args[0]
    assert transport.send_message.call_args.kwargs["to_addrs"] == ["qa1@example.invalid"]
    csv = next(message.iter_attachments()).get_payload(decode=True).decode("utf-8-sig")
    assert len(csv.splitlines()) == 2 and "11/12/2026" in csv
    EmailRecipient.query.filter_by(subject_id=sid).update({"is_selected": True})
    db.session.commit()
    with pytest.raises(ValueError):
        task(*args)
    transport.send_message.assert_called_once()
