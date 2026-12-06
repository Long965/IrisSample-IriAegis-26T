"""Reuse HTTP regressions with ephemeral SQLite, NOT PostgreSQL lock evidence.

No external database/network, no device. SQLite ignores FOR UPDATE; advisory
functions below are no-ops. These tests verify routes, auth, transactions and
projections only. Dedicated PostgreSQL suite remains a separate required gate.
"""
from itertools import count
from pathlib import Path
import secrets
import sys

import pytest
import sqlalchemy as sa

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "phase1"))

from test_attendance_sessions import (  # noqa: E402,F401
    test_multiple_sessions_same_day_and_retry_identity,
    test_close_reopen_keeps_first_roster_and_state_history,
    test_empty_roster_stays_empty_on_reopen,
    test_future_and_draft_close_do_not_create_snapshot,
    test_outside_semester_is_rejected,
    test_assignment_scope,
    test_reassignment_revokes_session_management,
    test_strict_payload_and_no_legacy_mutation,
)
from test_session_results import (  # noqa: E402,F401
    test_correction_audit_retry_conflict_and_reopen,
    test_correction_requires_frozen_roster_opening_reason_and_scope,
    test_unrecorded_and_zero_attendance_are_explicit,
)
from test_session_reports import (  # noqa: E402,F401
    test_report_student_and_session_filters_share_frozen_csv_dataset,
    test_report_identity_filters_validate_without_scope_leaks,
    test_report_utc_dates_shared_csv_boundaries_and_strict_validation,
    test_report_frozen_denominator_reopening_corrections_and_csv,
    test_report_permissions_pagination_and_formula_identifiers,
)


@pytest.fixture
def actors(monkeypatch):
    monkeypatch.setenv("DATABASE_URL", "sqlite:///:memory:")
    monkeypatch.setenv("SECRET_KEY", secrets.token_urlsafe(32))
    from app import create_app, db
    from app.auth import create_admin_token, hash_password
    from app.models import Admin, Enrollment, Student, Subject

    app = create_app()
    app.config["TESTING"] = True
    with app.app_context():
        seq = count(1)

        def initialize(connection, _):
            connection.execute("PRAGMA foreign_keys=ON")
            connection.create_function("nextval", 1, lambda _: next(seq))
            connection.create_function("hashtextextended", 2, lambda *_: 0)
            connection.create_function("pg_advisory_xact_lock", 1, lambda _: 0)

        sa.event.listen(db.engine, "connect", initialize)
        db.create_all()
        result = {"client": app.test_client()}
        for label, role in [("super", "SUPER_ADMIN"), ("teacher", "ADMIN"), ("other", "ADMIN")]:
            actor = Admin(admin_id=label, email=label + "@example.invalid", full_name=label,
                          role=role, password=hash_password(secrets.token_urlsafe(18)))
            db.session.add(actor)
            db.session.flush()
            result[label] = {"Authorization": "Bearer " + create_admin_token(actor, "access")}
        db.session.add_all([Subject(subject_id="OWN", subject_name="Owned", instructor_id="teacher"),
                            Subject(subject_id="OTHER", subject_name="Other", instructor_id="other"),
                            Student(student_id="S1", full_name="Existing student"),
                            Student(student_id="S2", full_name="Other student")])
        db.session.flush()
        db.session.add_all([Enrollment(student_id="S1", subject_id="OWN"),
                            Enrollment(student_id="S2", subject_id="OTHER")])
        db.session.commit()
        yield result
        db.session.remove()
        db.engine.dispose()

from test_session_face import (
    test_face_duplicate_retry_audit_and_same_day_sessions,
    test_face_enforces_scope_state_roster_and_strict_payload,
    test_face_uses_server_window_and_reopening_does_not_extend_it,
)


def test_face_event_projection_matches_android_session_contract(actors):
    """Real route/serializer must retain identity on initial write and replay."""
    from uuid import uuid4
    from test_attendance_sessions import create, state
    from test_session_face import face

    session_id = create(actors).json["session"]["session_id"]
    assert state(actors, session_id, "OPEN", 0).status_code == 200
    request = {"event_id": str(uuid4()), "expected_session_version": 1}
    for expected_status in (201, 200):
        response = face(actors, session_id, request)
        assert response.status_code == expected_status
        body = response.json
        assert body["event"].get("session_id") == session_id
        assert body["event"]["student_id"] == body["result"]["student_id"] == "S1"
        assert body["event"]["event_id"] == request["event_id"]
        assert body["event"]["after_method"] == body["result"]["method"] == "FACE"
        assert body["result"]["session_id"] == session_id
