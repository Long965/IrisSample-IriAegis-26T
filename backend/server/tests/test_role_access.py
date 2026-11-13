"""Role boundaries for the attendance API."""

import io
import uuid

import pytest
from sync_helpers import auth_headers, new_code, new_uuid, subject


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
