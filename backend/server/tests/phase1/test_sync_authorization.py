import pytest
from conftest import change


@pytest.mark.parametrize("actor", ["teacher", "super"])
def test_profile_sync_cannot_forge_iris_enrollment(actors, actor):
    from app.models import Admin
    target = Admin.query.filter_by(admin_id=actor).one()
    response = actors["client"].post("/api/v1/sync/push", headers=actors[actor], json={
        "changes": [change("admin", {"admin_id": actor, "role": target.role, "has_iris": 1}, record_uuid=target.uuid)]})
    assert response.status_code == 403
    assert Admin.query.filter_by(admin_id=actor).one().has_iris == 0
    # Sending the unchanged legacy flag must still allow an ordinary profile update.
    response = actors["client"].post("/api/v1/sync/push", headers=actors[actor], json={
        "changes": [change("admin", {"admin_id": actor, "role": target.role,
                      "has_iris": 0, "full_name": "Updated"}, record_uuid=target.uuid)]})
    assert response.status_code == 200
    assert Admin.query.filter_by(admin_id=actor).one().full_name == "Updated"


@pytest.mark.parametrize("table", ["admin", "admins", " Admin ", " ADMINS\t"])
@pytest.mark.parametrize("shape", ["list", "object"])
def test_aliases_cannot_bypass_admin_authorization(actors, table, shape):
    from app.models import Admin
    target = Admin.query.filter_by(admin_id="other").first()
    row = {"admin_id": "other", "role": "SUPER_ADMIN", "uuid": target.uuid}
    body = {"changes": [change(table, row, record_uuid=target.uuid)]} if shape == "list" else {table: [row]}
    response = actors["client"].post("/api/v1/sync/push", json=body, headers=actors["teacher"])
    assert response.status_code == 403
    assert Admin.query.filter_by(admin_id="other").first().role == "ADMIN"


@pytest.mark.parametrize("table", ["subjects", " Subject "])
def test_subject_uuid_and_natural_key_cannot_escape_scope(actors, table):
    from app.models import Subject
    target = Subject.query.filter_by(subject_id="OTHER").first()
    response = actors["client"].post("/api/v1/sync/push", headers=actors["teacher"], json={
        "changes": [change(table, {"subject_id": "OWN", "subject_name": "Hijacked",
                                  "instructor_id": "teacher"}, record_uuid=target.uuid)]})
    assert response.status_code == 403
    assert Subject.query.filter_by(subject_id="OTHER").first().subject_name == "Other"


def test_teacher_cannot_delete_student_even_only_enrolled_in_own_subject(actors):
    from app.models import Student
    target = Student.query.filter_by(student_id="S1").first()
    response = actors["client"].post("/api/v1/sync/push", headers=actors["teacher"], json={
        "changes": [change("students", {"student_id": "S1"}, "DELETE", target.uuid)]})
    assert response.status_code == 403
    assert Student.query.filter_by(student_id="S1").first().deleted_at is None


def test_checkin_requires_student_membership(actors):
    from app.models import CheckinHistory
    response = actors["client"].post("/api/v1/sync/push", headers=actors["teacher"], json={
        "changes": [change("checkin_history", {"student_id": "S2", "subject_id": "OWN",
                    "checkin_date": "27/11/2026", "checkin_time": "08:00:00"}, "INSERT")]})
    assert response.status_code == 403
    assert CheckinHistory.query.count() == 0


def test_deleted_pending_enrollment_cannot_authorize_checkin(actors):
    from app.models import CheckinHistory
    response = actors['client'].post('/api/v1/sync/push', headers=actors['teacher'], json={
        'changes': [change('enrollments', {'student_id': 'S2', 'subject_id': 'OWN',
                                         'deleted_at': 2000000000000}),
                    change('checkin_history', {'student_id': 'S2', 'subject_id': 'OWN',
                        'checkin_date': '27/11/2026', 'checkin_time': '08:00:00'}, 'INSERT')]})
    assert response.status_code == 403
    assert CheckinHistory.query.count() == 0


@pytest.mark.parametrize('role', ['teacher', 'super'])
def test_disabled_student_cannot_checkin_even_with_retained_membership(actors, role):
    from app import db
    from app.models import Student, CheckinHistory
    from app.repositories.base_repository import BaseRepository
    Student.query.filter_by(student_id='S1').one().deleted_at = BaseRepository.get_current_time()
    db.session.commit()
    response = actors['client'].post('/api/v1/sync/push', headers=actors[role], json={
        'changes': [change('checkin_history', {'student_id': 'S1', 'subject_id': 'OWN',
                        'checkin_date': '27/11/2026', 'checkin_time': '08:00:00'}, 'INSERT')]})
    assert response.status_code == 403
    assert CheckinHistory.query.count() == 0


def test_teacher_cannot_reactivate_disabled_student(actors):
    from app import db
    from app.models import Student
    from app.repositories.base_repository import BaseRepository
    student = Student.query.filter_by(student_id='S1').one()
    student.deleted_at = BaseRepository.get_current_time()
    db.session.commit()
    response = actors['client'].post('/api/v1/sync/push', headers=actors['teacher'], json={
        'changes': [change('students', {'student_id': 'S1', 'full_name': 'Reactivated', 'deleted_at': None},
                           record_uuid=student.uuid)]})
    assert response.status_code == 403
    assert Student.query.filter_by(student_id='S1').one().deleted_at is not None


def test_unknown_table_is_rejected_instead_of_silently_ignored(actors):
    response = actors["client"].post("/api/v1/sync/push", headers=actors["super"],
                                     json={"not_a_table": [{"value": 1}]})
    assert response.status_code == 422


def test_noncanonical_valid_alias_still_updates_owned_subject(actors):
    from app.models import Subject
    target = Subject.query.filter_by(subject_id="OWN").first()
    response = actors["client"].post("/api/v1/sync/push", headers=actors["teacher"], json={
        "changes": [change(" Subject ", {"subject_id": "OWN", "subject_name": "Updated",
                    "instructor_id": "teacher"}, record_uuid=target.uuid)]})
    assert response.status_code == 200
    assert Subject.query.filter_by(subject_id="OWN").first().subject_name == "Updated"


def test_unrecognized_role_cannot_use_sync(actors):
    from app import db
    from app.models import Admin
    account = Admin.query.filter_by(admin_id="teacher").first()
    account.role = "UNRECOGNIZED"
    db.session.commit()
    response = actors["client"].get("/api/v1/sync/pull", headers=actors["teacher"])
    assert response.status_code == 403


def test_repository_rejects_writes_without_authenticated_actor(actors):
    from app.repositories.sync_repository import SyncRepository
    with pytest.raises(PermissionError):
        SyncRepository.push_changes({"students": [{"student_id": "NEW", "full_name": "Unauthorized"}]})


def test_last_super_admin_cannot_be_deleted(actors):
    from app.models import Admin
    target = Admin.query.filter_by(admin_id="super").first()
    response = actors["client"].post("/api/v1/sync/push", headers=actors["super"], json={
        "changes": [change("admin", {"admin_id": "super"}, "DELETE", target.uuid)]})
    assert response.status_code == 403
    assert Admin.query.filter_by(admin_id="super").first().deleted_at is None


def test_unknown_role_cannot_be_created_by_sync(actors):
    response = actors["client"].post("/api/v1/sync/push", headers=actors["super"], json={
        "admin": [{"admin_id": "UNKNOWN", "email": "unknown@example.invalid", "full_name": "Unknown",
                   "role": "UNRECOGNIZED", "password": "test-only-password"}]})
    assert response.status_code == 422


def test_different_device_uuids_do_not_duplicate_a_legacy_daily_checkin(actors):
    from app.models import CheckinHistory
    row = {"student_id": "S1", "subject_id": "OWN", "checkin_date": "27/11/2026", "checkin_time": "07:00:00"}
    for attempt in range(2):
        body = {"changes": [change("checkin_history", {**row, "checkin_time": "07:00:00" if attempt == 0 else "09:00:00"}, "INSERT")]}
        response = actors["client"].post("/api/v1/sync/push", headers=actors["teacher"], json=body)
        assert response.status_code == 200
    assert CheckinHistory.query.count() == 1
    assert CheckinHistory.query.first().checkin_time == "07:00:00"


def test_two_concurrent_devices_keep_one_daily_checkin(actors, isolated_app):
    from concurrent.futures import ThreadPoolExecutor
    from threading import Barrier
    from app.models import CheckinHistory
    barrier = Barrier(2)
    def post(_):
        with isolated_app.test_client() as client:
            barrier.wait(timeout=10)
            return client.post("/api/v1/sync/push", headers=actors["teacher"], json={
                "changes": [change("checkin_history", {"student_id": "S1", "subject_id": "OWN",
                    "checkin_date": "27/11/2026", "checkin_time": "07:00:00"}, "INSERT")]}).status_code
    with ThreadPoolExecutor(max_workers=2) as workers:
        assert list(workers.map(post, range(2))) == [200, 200]
    assert CheckinHistory.query.count() == 1


@pytest.mark.parametrize('new_student', [False, True])
def test_failed_enrollment_rolls_back_dependent_outbox_changes(actors, new_student):
    from app.models import Student, Enrollment, CheckinHistory
    student_id = 'NEW' if new_student else 'S2'
    changes = ([change('students', {'student_id': student_id, 'full_name': 'New'}, 'INSERT')]
               if new_student else [])
    changes += [change('enrollments', {'student_id': student_id, 'subject_id': 'OWN',
                                     'enrollment_status': 'x' * 51}, 'INSERT'),
                change('checkin_history', {'student_id': student_id, 'subject_id': 'OWN',
                    'checkin_date': '27/11/2026', 'checkin_time': '08:00:00'}, 'INSERT')]
    response = actors['client'].post('/api/v1/sync/push', headers=actors['teacher'],
                                     json={'changes': changes})
    assert response.status_code == 200
    assert CheckinHistory.query.count() == 0
    assert Enrollment.query.filter_by(student_id=student_id, subject_id='OWN').first() is None
    if new_student:
        assert Student.query.filter_by(student_id=student_id).first() is None
    assert response.json['synced_change_ids'] == []
    assert set(response.json['failed_change_ids']) == {row['change_id'] for row in changes}
    assert all(count == 0 for count in response.json['applied'].values())


@pytest.mark.parametrize('protected_row,sql', [
    ('assignment', "UPDATE subjects SET instructor_id='other' WHERE subject_id='OWN'"),
    ('membership', "UPDATE enrollments SET deleted_at=now() WHERE student_id='S1' AND subject_id='OWN'"),
    ('principal', "UPDATE admin SET password='changed' WHERE admin_id='teacher'"),
])
def test_sync_holds_authorization_until_commit(actors, isolated_app, monkeypatch, protected_row, sql):
    from concurrent.futures import ThreadPoolExecutor
    from threading import Event
    import sqlalchemy as sa
    from sqlalchemy.exc import OperationalError
    from app import db
    from app import authorization
    from app.models import CheckinHistory
    authorized, release = Event(), Event()
    original = authorization.authorize_sync_push

    def pause_after_authorization(*args, **kwargs):
        result = original(*args, **kwargs)
        authorized.set()
        assert release.wait(timeout=10)
        return result

    monkeypatch.setattr(authorization, 'authorize_sync_push', pause_after_authorization)
    engine = db.engine

    def post():
        with isolated_app.test_client() as client:
            return client.post('/api/v1/sync/push', headers=actors['teacher'], json={
                'changes': [change('checkin_history', {'student_id': 'S1', 'subject_id': 'OWN',
                    'checkin_date': '27/11/2026', 'checkin_time': '08:00:00'}, 'INSERT')]}).status_code

    with ThreadPoolExecutor(max_workers=1) as worker:
        future = worker.submit(post)
        try:
            assert authorized.wait(timeout=10)
            with engine.connect() as connection:
                connection.execute(sa.text("SET LOCAL lock_timeout='300ms'"))
                with pytest.raises(OperationalError, match='lock timeout'):
                    connection.execute(sa.text(sql))
                connection.rollback()
        finally:
            release.set()
        assert future.result(timeout=10) == 200
    assert CheckinHistory.query.count() == 1


def test_credential_revoked_after_route_authentication_cannot_write(actors, monkeypatch):
    import sqlalchemy as sa
    from app import db, authorization
    from app.models import CheckinHistory
    original = authorization.authorize_sync_push

    def revoke_then_authorize(*args, **kwargs):
        with db.engine.begin() as connection:
            connection.execute(sa.text("UPDATE admin SET password='revoked' WHERE admin_id='teacher'"))
        return original(*args, **kwargs)

    monkeypatch.setattr(authorization, 'authorize_sync_push', revoke_then_authorize)
    response = actors['client'].post('/api/v1/sync/push', headers=actors['teacher'], json={
        'changes': [change('checkin_history', {'student_id': 'S1', 'subject_id': 'OWN',
            'checkin_date': '27/11/2026', 'checkin_time': '08:00:00'}, 'INSERT')]})
    assert response.status_code == 403
    assert CheckinHistory.query.count() == 0
