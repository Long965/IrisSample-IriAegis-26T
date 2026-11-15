"""Account notifications use server SMTP and enforce the actor's role."""

import base64
import sys
from pathlib import Path
from types import SimpleNamespace

from flask import Flask, g

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app import routes


def test_account_notification_role_and_recipient(monkeypatch):
    monkeypatch.setenv("BREVO_SMTP_LOGIN", "test-login")
    monkeypatch.setenv("BREVO_SMTP_KEY", "test-key")
    monkeypatch.setenv("BREVO_SENDER_EMAIL", "sender@example.invalid")
    delivered = []

    class FakeSmtp:
        def __init__(self, *args, **kwargs):
            pass

        def __enter__(self):
            return self

        def __exit__(self, *args):
            pass

        def starttls(self, **kwargs):
            pass

        def login(self, *args):
            pass

        def send_message(self, message):
            delivered.append(message)

    monkeypatch.setattr(routes.smtplib, "SMTP", FakeSmtp)
    flask_app = Flask(__name__)

    def post_as(role, event, recipient):
        with flask_app.test_request_context(
                "/api/v1/email/account-notification", method="POST",
                json={"event": event, "recipient": recipient,
                      "name": "Test Admin", "details": "Changed profile"}):
            g.current_admin = SimpleNamespace(role=role, email="self@example.invalid")
            return routes.send_account_notification()[1]

    assert post_as("ADMIN", "account_created", "other@example.invalid") == 403
    assert not delivered
    assert post_as("ADMIN", ["bad"], "other@example.invalid") == 422
    assert post_as("ADMIN", "profile_updated", "other@example.invalid") == 200
    assert delivered[-1]["To"] == "self@example.invalid"
    assert post_as("SUPER_ADMIN", "account_created", "other@example.invalid") == 200
    assert delivered[-1]["To"] == "other@example.invalid"
    monkeypatch.delenv("BREVO_SMTP_KEY")
    assert post_as("SUPER_ADMIN", "account_created", "other@example.invalid") == 503
    assert len(delivered) == 2


def test_report_email_sends_once_per_unique_address(monkeypatch):
    monkeypatch.setenv("BREVO_SMTP_LOGIN", "test-login")
    monkeypatch.setenv("BREVO_SMTP_KEY", "test-key")
    monkeypatch.setenv("BREVO_SENDER_EMAIL", "sender@example.invalid")
    delivered = []

    class FakeSmtp:
        def __init__(self, *args, **kwargs):
            pass

        def __enter__(self):
            return self

        def __exit__(self, *args):
            pass

        def starttls(self, **kwargs):
            pass

        def login(self, *args):
            pass

        def send_message(self, message):
            delivered.append(message)

    monkeypatch.setattr(routes.smtplib, "SMTP", FakeSmtp)
    flask_app = Flask(__name__)
    with flask_app.test_request_context(
            "/api/v1/email/report", method="POST",
            json={"recipients": ["QA@example.com", "qa@example.com", "other@example.com"],
                  "subject": "Report", "html": "<p>Report</p>",
                  "csv_base64": base64.b64encode(b"a,b\n").decode("ascii")}):
        g.current_admin = SimpleNamespace(role="SUPER_ADMIN")
        assert routes.send_report_email()[1] == 200
    assert len(delivered) == 1
    assert delivered[0]["To"] == "QA@example.com, other@example.com"
