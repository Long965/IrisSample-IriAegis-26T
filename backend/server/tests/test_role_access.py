"""Role boundaries for the attendance API."""

import io
import uuid

import pytest
from sync_helpers import auth_headers, new_code, new_uuid, student, subject


pytestmark = pytest.mark.api


@pytest.fixture(scope="module")
def lecturer_headers(api, v1):
    response = api.post(
        f"{v1}/auth/login",
        json={"email": "lecturer@hkdn.edu.vn", "password": "lecturer123"},
        timeout=10,
    )
    if response.status_code != 200:
        pytest.skip("Seeded lecturer account is unavailable")
    return {"Authorization": f"Bearer {response.json()['access_token']}"}


def test_lecturer_cannot_delete_admin_via_sync(api, v1, lecturer_headers):
    response = api.post(
        f"{v1}/sync/push",
        headers=lecturer_headers,
        json={"device_id": "role-test", "changes": [{
            "change_id": str(uuid.uuid4()),
            "uuid": str(uuid.uuid4()),
            "table_name": "admin",
            "operation": "DELETE",
            "updated_at": 1,
        }]},
        timeout=10,
    )
    assert response.status_code == 403


def test_lecturer_cannot_send_report_email(api, v1, lecturer_headers):
    response = api.post(f"{v1}/email/report", headers=lecturer_headers,
                        json={"recipients": ["test@example.com"], "subject": "Report",
                              "html": "<p>Report</p>", "csv_base64": ""}, timeout=10)
    assert response.status_code == 403


def test_lecturer_cannot_promote_self_via_sync(api, v1, lecturer_headers):
    response = api.post(
        f"{v1}/sync/push",
        headers=lecturer_headers,
        json={"device_id": "role-test", "changes": [{
            "change_id": str(uuid.uuid4()),
            "uuid": str(uuid.uuid4()),
            "table_name": "admin",
            "operation": "UPDATE",
            "payload": {"admin_id": "ADM_001", "role": "SUPER_ADMIN"},
            "updated_at": 1,
        }]},
        timeout=10,
    )
    assert response.status_code == 403


def test_lecturer_cannot_target_another_admin_uuid(api, v1, lecturer_headers):
    response = api.post(
        f"{v1}/sync/push",
        headers=lecturer_headers,
        json={"device_id": "role-test", "changes": [{
            "change_id": str(uuid.uuid4()),
            "uuid": "00000000-0000-4000-8000-000000000001",
            "table_name": "admin",
            "operation": "UPDATE",
            "payload": {"admin_id": "ADM_001", "role": "ADMIN"},
            "updated_at": 1,
        }]},
        timeout=10,
    )
    assert response.status_code == 403


def test_lecturer_can_sync_own_profile(api, v1, lecturer_headers):
    response = api.post(
        f"{v1}/sync/push",
        headers=lecturer_headers,
        json={"device_id": "role-test", "changes": [{
            "change_id": str(uuid.uuid4()),
            "uuid": str(uuid.uuid4()),
            "table_name": "admin",
            "operation": "UPDATE",
            "payload": {"admin_id": "ADM_001", "role": "ADMIN"},
            "updated_at": 1,
        }]},
        timeout=10,
    )
    assert response.status_code == 200
    assert response.json()["failed_change_ids"] == []


def test_lecturer_cannot_delete_unassigned_subject(api, v1, lecturer_headers):
    super_headers = auth_headers(api, v1)
    code, record_uuid = new_code("ROLE"), new_uuid()
    created = api.post(f"{v1}/sync/push", headers=super_headers,
                       json={"subjects": [{**subject(code, record_uuid),
                                           "instructor_id": "SADM_001"}]}, timeout=10)
    assert created.status_code == 200
    try:
        response = api.post(f"{v1}/sync/push", headers=lecturer_headers,
                            json={"device_id": "role-test", "changes": [{
                                "change_id": str(uuid.uuid4()),
                                "uuid": record_uuid,
                                "table_name": "subjects",
                                "operation": "DELETE",
                                "updated_at": 1,
                            }]}, timeout=10)
        assert response.status_code == 403
    finally:
        from datetime import datetime, timedelta, timezone
        future = int((datetime.now(timezone.utc) + timedelta(days=1)).timestamp() * 1000)
        api.post(f"{v1}/sync/push", headers=super_headers,
                 json={"device_id": "role-test", "changes": [{
                     "change_id": str(uuid.uuid4()), "uuid": record_uuid,
                     "table_name": "subjects", "operation": "DELETE", "updated_at": future,
                 }]}, timeout=10)


@pytest.mark.parametrize("import_type", ["admin", None])
def test_lecturer_cannot_import_admin_csv(api, v1, lecturer_headers, import_type):
    data = {"type": import_type} if import_type else {}
    response = api.post(
        f"{v1}/import/csv",
        headers=lecturer_headers,
        data=data,
        files={"file": ("admins.csv", io.BytesIO(b"admin_id,email,full_name,role\n"), "text/csv")},
        timeout=10,
    )
    assert response.status_code == 403


def test_refresh_token_cannot_read_profile(api, v1):
    login = api.post(
        f"{v1}/auth/login",
        json={"email": "lecturer@hkdn.edu.vn", "password": "lecturer123"},
        timeout=10,
    )
    if login.status_code != 200:
        pytest.skip("Seeded lecturer account is unavailable")
    response = api.get(
        f"{v1}/auth/me",
        headers={"Authorization": f"Bearer {login.json()['refresh_token']}"},
        timeout=10,
    )
    assert response.status_code == 401


def test_lecturer_reads_only_assigned_data(api, v1, lecturer_headers):
    subjects = api.get(f"{v1}/subjects", headers=lecturer_headers, timeout=10)
    assert subjects.status_code == 200
    assert all(row["instructor_id"] == "ADM_001" for row in subjects.json()["subjects"])

    admins = api.get(f"{v1}/admins", headers=lecturer_headers, timeout=10)
    assert admins.status_code == 200
    assert {row["admin_id"] for row in admins.json()["admins"]} == {"ADM_001"}

    pull = api.get(f"{v1}/sync/pull?since_seq=0&limit=500",
                   headers=lecturer_headers, timeout=10)
    assert pull.status_code == 200
    for change in pull.json()["changes"]:
        row = change["payload"]
        if change["table_name"] == "admin":
            assert row["admin_id"] == "ADM_001"
        if change["table_name"] == "subjects":
            assert row["instructor_id"] == "ADM_001"


@pytest.mark.parametrize("table_name,payload", [
    ("students", {"student_id": "OUTSIDE_CLASS", "full_name": "Outside"}),
    ("enrollments", {"student_id": "OUTSIDE_CLASS", "subject_id": "OUTSIDE_SUBJECT"}),
    ("checkin_history", {"student_id": "OUTSIDE_CLASS", "subject_id": "OUTSIDE_SUBJECT"}),
    ("email_recipients", {"subject_id": "OUTSIDE_SUBJECT", "email_address": "outside@example.com"}),
])
def test_lecturer_cannot_push_unassigned_related_data(api, v1, lecturer_headers,
                                                       table_name, payload):
    response = api.post(f"{v1}/sync/push", headers=lecturer_headers,
                        json={"device_id": "role-test", "changes": [{
                            "change_id": str(uuid.uuid4()), "uuid": str(uuid.uuid4()),
                            "table_name": table_name, "operation": "INSERT",
                            "payload": payload, "updated_at": 1,
                        }]}, timeout=10)
    assert response.status_code == 403


def test_lecturer_cannot_import_students_for_unassigned_subject(api, v1, lecturer_headers):
    response = api.post(
        f"{v1}/import/csv", headers=lecturer_headers,
        files={"file": ("students.csv", io.BytesIO(
            b"student_id,full_name,subject_id\nS1,Student,OUTSIDE_SUBJECT\n"), "text/csv")},
        timeout=10,
    )
    assert response.status_code == 403


def test_lecturer_can_sync_assigned_subject_and_student(api, v1, lecturer_headers):
    code, sid = new_code("ASSIGN"), new_code("STU")
    subject_uuid, student_uuid, enrollment_uuid = new_uuid(), new_uuid(), new_uuid()
    initial_status = api.get(f"{v1}/sync/status", headers=lecturer_headers, timeout=10).json()
    before = initial_status["latest_seq"]
    payload = {
        "subjects": [{**subject(code, subject_uuid), "instructor_id": "ADM_001"}],
        "students": [student(sid, student_uuid)],
        "enrollments": [{"uuid": enrollment_uuid, "student_id": sid, "subject_id": code}],
    }
    created = api.post(f"{v1}/sync/push", headers=lecturer_headers, json=payload, timeout=10)
    assert created.status_code == 200
    try:
        updated_status = api.get(f"{v1}/sync/status", headers=lecturer_headers, timeout=10).json()
        assert updated_status["scope_signature"] != initial_status["scope_signature"]
        pulled = api.get(f"{v1}/sync/pull?since_seq={before}&limit=50",
                         headers=lecturer_headers, timeout=10)
        assert pulled.status_code == 200
        ids = {change["uuid"] for change in pulled.json()["changes"]}
        assert {subject_uuid, student_uuid, enrollment_uuid}.issubset(ids)
    finally:
        super_headers = auth_headers(api, v1)
        from datetime import datetime, timedelta, timezone
        future = int((datetime.now(timezone.utc) + timedelta(days=1)).timestamp() * 1000)
        api.post(f"{v1}/sync/push", headers=super_headers,
                 json={"device_id": "role-test", "changes": [
                     {"change_id": new_uuid(), "uuid": record_uuid, "table_name": table,
                      "operation": "DELETE", "updated_at": future}
                     for table, record_uuid in (("enrollments", enrollment_uuid),
                                                ("students", student_uuid),
                                                ("subjects", subject_uuid))
                 ]}, timeout=10)


def test_new_enrollment_includes_old_student_and_revokes_access_on_delete(
        api, v1, lecturer_headers):
    super_headers = auth_headers(api, v1)
    subject_id, student_id = new_code("LATE"), new_code("OLDSTU")
    subject_uuid, student_uuid, enrollment_uuid = new_uuid(), new_uuid(), new_uuid()
    created_student = api.post(f"{v1}/sync/push", headers=super_headers,
                               json={"students": [student(student_id, student_uuid)]}, timeout=10)
    assert created_student.status_code == 200
    before = api.get(f"{v1}/sync/status", headers=super_headers, timeout=10).json()["latest_seq"]
    try:
        created = api.post(f"{v1}/sync/push", headers=lecturer_headers, json={
            "subjects": [{**subject(subject_id, subject_uuid), "instructor_id": "ADM_001"}],
            "enrollments": [{"uuid": enrollment_uuid, "student_id": student_id,
                             "subject_id": subject_id}],
        }, timeout=10)
        assert created.status_code == 200

        pulled = api.get(f"{v1}/sync/pull?since_seq={before}&limit=50",
                         headers=lecturer_headers, timeout=10)
        assert pulled.status_code == 200
        changes = pulled.json()["changes"]
        assert not any(change["table_name"] == "students" and
                       change["payload"]["student_id"] == student_id for change in changes)
        enrollment = next(change for change in changes if change["uuid"] == enrollment_uuid)
        assert enrollment["payload"]["student"]["student_id"] == student_id

        from datetime import datetime, timedelta, timezone
        future = int((datetime.now(timezone.utc) + timedelta(days=1)).timestamp() * 1000)
        removed = api.post(f"{v1}/sync/push", headers=lecturer_headers,
                           json={"device_id": "role-test", "changes": [{
                               "change_id": new_uuid(), "uuid": enrollment_uuid,
                               "table_name": "enrollments", "operation": "DELETE",
                               "updated_at": future,
                           }]}, timeout=10)
        assert removed.status_code == 200
        visible = api.get(f"{v1}/students?limit=500", headers=lecturer_headers, timeout=10)
        assert visible.status_code == 200
        assert student_id not in {row["student_id"] for row in visible.json()["students"]}
        denied = api.post(f"{v1}/sync/push", headers=lecturer_headers, json={
            "students": [{"student_id": student_id, "uuid": student_uuid,
                          "full_name": "Should not change"}],
        }, timeout=10)
        assert denied.status_code == 403
    finally:
        from datetime import datetime, timedelta, timezone
        future = int((datetime.now(timezone.utc) + timedelta(days=2)).timestamp() * 1000)
        api.post(f"{v1}/sync/push", headers=super_headers,
                 json={"device_id": "role-test", "changes": [
                     {"change_id": new_uuid(), "uuid": record_uuid,
                      "table_name": table, "operation": "DELETE", "updated_at": future}
                     for table, record_uuid in (("enrollments", enrollment_uuid),
                                                ("students", student_uuid),
                                                ("subjects", subject_uuid))
                 ]}, timeout=10)
