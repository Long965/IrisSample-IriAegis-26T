"""Worker import audit on an ephemeral SQLite database, no queue/network/device."""
import pytest
from flask import current_app

from test_session_http_sqlite import actors
from test_csv_worker_integrity import (
    identity, run_import,
    test_worker_rechecks_password_revocation_before_writing,
    test_worker_rechecks_subject_reassignment,
    test_sql_error_in_one_row_does_not_poison_following_rows,
    test_existing_student_is_enrolled_without_profile_overwrite,
    test_new_student_with_invalid_course_is_not_partially_imported,
)


@pytest.fixture
def isolated_app(actors):
    return current_app._get_current_object()


def test_partial_import_audits_only_committed_rows_and_correlates_summary(actors, isolated_app, monkeypatch):
    from app.models import AuditEvent, Student, Enrollment
    duplicate_uuid = Student.query.filter_by(student_id="S1").one().uuid
    content = ("student_id,full_name,uuid,subject_id\nBAD,Bad," + duplicate_uuid
               + ",OWN\nGOOD,Good,synthetic-good,OWN\nS2,Replacement,,OWN\n")
    result = run_import(isolated_app, monkeypatch, csv_content=content,
                        actor_id="super", actor_stamp=identity("super"))
    assert (result["imported"], result["updated"], result["skipped"]) == (1, 1, 1)
    events = AuditEvent.query.all()
    assert len(events) == 4
    assert len({event.request_id for event in events}) == 1
    assert all(event.actor_id == "super" and event.actor_type == "ADMIN" for event in events)
    created = AuditEvent.query.filter_by(action="CSV_CREATE").one()
    assert (created.target_type, created.target_id, created.result) == ("STUDENTS", "synthetic-good", "SUCCESS")
    memberships = Enrollment.query.filter(Enrollment.student_id.in_(["GOOD", "S2"]),
                                         Enrollment.subject_id == "OWN").all()
    assert {event.target_id for event in events if event.action == "CSV_ENROLL"} == {row.uuid for row in memberships}
    summary = AuditEvent.query.filter_by(action="CSV_IMPORT").one()
    assert summary.result == "PARTIAL" and summary.target_id == summary.request_id
    assert Student.query.filter_by(student_id="BAD").first() is None


@pytest.mark.parametrize("kind,content,target", [
    ("subjects", "subject_id,subject_name\nNEW,New course\n", "SUBJECTS"),
    ("students", "student_id,full_name\nNEW,New student\n", "STUDENTS"),
])
def test_successful_import_summary_and_row(actors, isolated_app, monkeypatch, kind, content, target):
    from app.models import AuditEvent
    result = run_import(isolated_app, monkeypatch, csv_content=content, import_type=kind,
                        actor_id="super", actor_stamp=identity("super"))
    assert result["imported"] == 1
    assert AuditEvent.query.count() == 2
    assert AuditEvent.query.filter_by(action="CSV_CREATE").one().target_type == target
    assert AuditEvent.query.filter_by(action="CSV_IMPORT").one().result == "SUCCESS"


def test_all_rejected_rows_never_claim_success(actors, isolated_app, monkeypatch):
    from app.models import AuditEvent
    result = run_import(isolated_app, monkeypatch, csv_content="student_id,full_name\nBAD,\n",
                        actor_id="super", actor_stamp=identity("super"))
    assert result["skipped"] == 1
    summary = AuditEvent.query.one()
    assert summary.action == "CSV_IMPORT" and summary.result == "REJECTED"


def test_account_import_audit_excludes_credentials_and_contact(actors, isolated_app, monkeypatch):
    import secrets
    from app.models import Admin, AuditEvent
    password = secrets.token_urlsafe(20)
    content = "admin_id,email,full_name,password\nAUDITSTAFF,auditstaff@example.invalid,Synthetic staff," + password + "\n"
    result = run_import(isolated_app, monkeypatch, csv_content=content, import_type="admin",
                        actor_id="super", actor_stamp=identity("super"))
    assert result["imported"] == 1
    target = Admin.query.filter_by(admin_id="AUDITSTAFF").one()
    event = AuditEvent.query.filter_by(action="CSV_CREATE").one()
    assert event.target_type == "ADMIN" and event.target_id == target.uuid
    metadata = str([{c.name: getattr(row, c.name) for c in AuditEvent.__table__.columns}
                    for row in AuditEvent.query.all()])
    assert not any(value in metadata for value in (password, target.password, target.email, target.full_name))


def test_course_update_audit_and_revoked_worker_denial(actors, isolated_app, monkeypatch):
    from app import db
    from app.models import Admin, AuditEvent, Subject
    result = run_import(isolated_app, monkeypatch,
                        csv_content="subject_id,subject_name\nOWN,Changed course\n", import_type="subjects",
                        actor_id="super", actor_stamp=identity("super"))
    assert result["updated"] == 1
    event = AuditEvent.query.filter_by(action="CSV_UPDATE").one()
    assert event.target_id == db.session.get(Subject, "OWN").uuid
    stamp = identity("teacher")
    db.session.get(Admin, "teacher").is_active = False
    db.session.commit()
    with pytest.raises(PermissionError):
        run_import(isolated_app, monkeypatch, csv_content="student_id,full_name\nDENIED,Denied\n",
                   default_subject_id="OWN", actor_id="teacher", actor_stamp=stamp)
    assert AuditEvent.query.count() == 2
