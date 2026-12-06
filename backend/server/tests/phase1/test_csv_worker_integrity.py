import pytest


def run_import(isolated_app, monkeypatch, **kwargs):
    import app.tasks as tasks
    monkeypatch.setattr(tasks, 'create_app', lambda: isolated_app)
    return tasks.process_csv_import(**kwargs)


def identity(label):
    from app.models import Admin
    from app.auth import _credential_stamp
    return _credential_stamp(Admin.query.filter_by(admin_id=label).one())


def test_worker_rechecks_password_revocation_before_writing(actors, isolated_app, monkeypatch):
    from app import db
    from app.models import Admin, Student
    stamp = identity('teacher')
    Admin.query.filter_by(admin_id='teacher').one().password = 'changed-hash'
    db.session.commit()
    with pytest.raises(PermissionError):
        run_import(isolated_app, monkeypatch, csv_content='student_id,full_name\nNEW,New\n',
                   default_subject_id='OWN', actor_id='teacher', actor_stamp=stamp)
    assert Student.query.filter_by(student_id='NEW').first() is None


def test_worker_rechecks_subject_reassignment(actors, isolated_app, monkeypatch):
    from app import db
    from app.models import Subject, Student
    stamp = identity('teacher')
    Subject.query.filter_by(subject_id='OWN').one().instructor_id = 'other'
    db.session.commit()
    with pytest.raises(PermissionError):
        run_import(isolated_app, monkeypatch, csv_content='student_id,full_name\nNEW,New\n',
                   default_subject_id='OWN', actor_id='teacher', actor_stamp=stamp)
    assert Student.query.filter_by(student_id='NEW').first() is None


def test_sql_error_in_one_row_does_not_poison_following_rows(actors, isolated_app, monkeypatch):
    from app.models import Student
    content = 'student_id,full_name,uuid\nBAD,Bad,' + Student.query.filter_by(student_id='S1').one().uuid + '\nGOOD,Good,unique-worker-test\n'
    result = run_import(isolated_app, monkeypatch, csv_content=content,
                        actor_id='super', actor_stamp=identity('super'))
    assert result['imported'] == 1
    assert result['skipped'] == 1
    assert Student.query.filter_by(student_id='BAD').first() is None
    assert Student.query.filter_by(student_id='GOOD').first() is not None
    assert 'unique-worker-test' not in str(result['errors'])


def test_existing_student_is_enrolled_without_profile_overwrite(actors, isolated_app, monkeypatch):
    from app.models import Student, Enrollment
    result = run_import(isolated_app, monkeypatch, csv_content='student_id,full_name\nS2,Replacement\n',
                        default_subject_id='OWN', actor_id='teacher', actor_stamp=identity('teacher'))
    assert result['updated'] == 1
    assert Student.query.filter_by(student_id='S2').one().full_name == 'Other student'
    assert Enrollment.query.filter_by(student_id='S2', subject_id='OWN', deleted_at=None).one()


@pytest.mark.parametrize('subject_id', ['MISSING', 'OTHER'])
def test_new_student_with_invalid_course_is_not_partially_imported(
        actors, isolated_app, monkeypatch, subject_id):
    from app import db
    from app.models import Subject, Student, Enrollment
    if subject_id == 'OTHER':
        from datetime import datetime
        Subject.query.filter_by(subject_id=subject_id).one().deleted_at = datetime.utcnow()
        db.session.commit()
    result = run_import(isolated_app, monkeypatch,
                        csv_content='student_id,full_name,subject_id\nBAD,Bad,' + subject_id + '\nGOOD,Good,OWN\n',
                        actor_id='super', actor_stamp=identity('super'))
    assert result['imported'] == 1
    assert result['skipped'] == 1
    assert Student.query.filter_by(student_id='BAD').first() is None
    assert Enrollment.query.filter_by(student_id='BAD').first() is None
    assert Enrollment.query.filter_by(student_id='GOOD', subject_id='OWN').one()
