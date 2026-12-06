"""Real PostgreSQL tests; refuse to run against the application database."""
import os
import secrets
import uuid
from urllib.parse import urlparse

import pytest
import sqlalchemy as sa


@pytest.fixture
def isolated_app(monkeypatch):
    url = urlparse(os.environ.get("DATABASE_URL", ""))
    if url.hostname != "iris-upgrade-test-db" or url.path != "/iris_phase1_test":
        pytest.fail("Phase 1 tests require the dedicated iris-upgrade-test-db/iris_phase1_test container")
    from app import create_app, db
    app = create_app()
    app.config["TESTING"] = True
    # These tests exercise authentication and data access, not Redis rate limiting.
    monkeypatch.setattr("app.routes._is_rate_limited", lambda *args: False)
    monkeypatch.setattr("app.routes._rate_limited", lambda *args: False)
    monkeypatch.setattr("app.routes._clear_login_limit", lambda *args: None)
    with app.app_context():
        db.session.execute(sa.text("TRUNCATE admin,subjects,students,enrollments,checkin_history,email_recipients CASCADE"))
        db.session.commit()
        yield app
        db.session.remove()


@pytest.fixture
def actors(isolated_app):
    from app import db
    from app.auth import hash_password
    from app.models import Admin, Subject, Student, Enrollment
    credentials = {}
    for label, role in [("super", "SUPER_ADMIN"), ("teacher", "ADMIN"), ("other", "ADMIN")]:
        password = secrets.token_urlsafe(18)
        admin = Admin(admin_id=label, email=f"{label}@example.invalid", full_name=label,
                      role=role, password=hash_password(password))
        db.session.add(admin)
        credentials[label] = {"email": admin.email, "password": password}
    db.session.flush()
    db.session.add_all([Subject(subject_id="OWN", subject_name="Owned", instructor_id="teacher"),
                        Subject(subject_id="OTHER", subject_name="Other", instructor_id="other"),
                        Student(student_id="S1", full_name="Existing student"),
                        Student(student_id="S2", full_name="Other student")])
    db.session.flush()
    db.session.add_all([Enrollment(student_id="S1", subject_id="OWN"),
                        Enrollment(student_id="S2", subject_id="OTHER")])
    db.session.commit()
    client = isolated_app.test_client()
    result = {"client": client, "credentials": credentials}
    for label, login in credentials.items():
        response = client.post("/api/v1/auth/login", json=login)
        assert response.status_code == 200
        result[label] = {"Authorization": "Bearer " + response.json["access_token"]}
        result[label + "_tokens"] = response.json
    return result


def change(table, payload, operation="UPDATE", record_uuid=None):
    return {"change_id": str(uuid.uuid4()), "uuid": record_uuid or str(uuid.uuid4()),
            "table_name": table, "operation": operation, "payload": payload,
            "updated_at": 2000000000000}
