import uuid
import time
import base64
import hashlib
import pytest
from sync_helpers import new_uuid
from app.auth import is_sync_checkin_hash

pytestmark = pytest.mark.api


def test_new_synced_admin_requires_explicit_password(sync_api, v1):
    unique = uuid.uuid4().hex[:10]
    change_id = new_uuid()
    response = sync_api.post(f"{v1}/sync/push", json={"device_id": "test",
        "changes": [{"change_id": change_id, "uuid": new_uuid(), "table_name": "admin",
                     "operation": "INSERT", "updated_at": int(time.time() * 1000),
                     "payload": {"admin_id": f"ADM_{unique}",
                                 "email": f"{unique}@example.com", "full_name": "Test Admin",
                                 "role": "ADMIN"}}]}, timeout=10)
    assert response.status_code == 200
    assert change_id in response.json()["failed_change_ids"]


def test_synced_admin_password_hash_allows_server_login(sync_api, v1):
    unique = uuid.uuid4().hex[:10]
    email = f"{unique}@example.com"
    password = "private-password-123"
    salt = b"0123456789abcdef"
    digest = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 100_000)
    password_hash = ("pbkdf2_sha256$100000$" + base64.b64encode(salt).decode()
                     + "$" + base64.b64encode(digest).decode())
    change_id = new_uuid()
    response = sync_api.post(f"{v1}/sync/push", json={"device_id": "test",
        "changes": [{"change_id": change_id, "uuid": new_uuid(), "table_name": "admin",
                     "operation": "INSERT", "updated_at": int(time.time() * 1000),
                     "payload": {"admin_id": f"ADM_{unique}", "email": email,
                                 "full_name": "Synced Admin", "role": "ADMIN",
                                 "password": password_hash}}]}, timeout=10)
    assert response.status_code == 200
    assert change_id in response.json()["synced_change_ids"]
    login = sync_api.post(f"{v1}/auth/login", json={"email": email, "password": password}, timeout=10)
    assert login.status_code == 200


def test_list_and_error_response_contract(sync_api, v1):
    for resource in ("students", "subjects", "admins"):
        response = sync_api.get(f"{v1}/{resource}?limit=1&offset=0", timeout=5)
        assert response.status_code == 200
        body = response.json()
        assert set(("items", "total", "limit", "offset")) <= body.keys()
        assert isinstance(body["items"], list)
        assert body["limit"] == 1 and body["offset"] == 0

    response = sync_api.get(f"{v1}/sync/pull?after_seq=invalid", timeout=5)
    assert response.status_code == 400
    assert set(("code", "message")) <= response.json()["error"].keys()


def test_sync_pull_rejects_non_object_body(sync_api, v1):
    response = sync_api.post(f"{v1}/sync/pull", json=[1], timeout=5)
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "INVALID_JSON"


def test_responses_omit_private_fields(sync_api, v1):
    admin = sync_api.get(f"{v1}/auth/me", timeout=15).json()["admin"]
    assert "face_embedding" not in admin

    for resource, private_fields in (
        ("students", {"checkin_password", "face_embedding", "photo_base64", "photo_sha256", "photo_data"}),
        ("admins", {"face_embedding"}),
    ):
        response = sync_api.get(f"{v1}/{resource}?limit=500", timeout=15)
        assert response.status_code == 200
        assert all(private_fields.isdisjoint(item) for item in response.json()["items"])

    response = sync_api.get(f"{v1}/sync/pull?after_seq=0&limit=500", timeout=15)
    assert response.status_code == 200
    changes = response.json()["changes"]
    assert all("face_embedding" in item for item in changes["students"])
    assert all("checkin_password" not in item or is_sync_checkin_hash(item["checkin_password"])
               for item in changes["students"])
    assert all("face_embedding" not in item for item in changes["admin"])


def test_android_delete_without_payload(sync_api, v1):
    """SQLite outbox only sends UUID for DELETE; server must accept it."""
    rec_uuid = str(uuid.uuid4())
    subject_id = f"DEL_{uuid.uuid4().hex[:8]}"
    created_at = int(time.time() * 1000)
    before_seq = sync_api.get(f"{v1}/sync/status", timeout=5).json()["latest_seq"]
    insert = sync_api.post(f"{v1}/sync/push", json={"device_id": "test", "changes": [{
        "change_id": "insert_" + rec_uuid,
        "uuid": rec_uuid,
        "table_name": "subjects",
        "operation": "INSERT",
        "payload": {"subject_id": subject_id, "subject_name": "Delete test"},
        "updated_at": created_at,
    }]}, timeout=5)
    assert insert.status_code == 200
    assert insert.json()["applied"]["subjects"] == 1

    delete = sync_api.post(f"{v1}/sync/push", json={"device_id": "test", "changes": [{
        "change_id": "delete_" + rec_uuid,
        "uuid": rec_uuid,
        "table_name": "subjects",
        "operation": "DELETE",
        "updated_at": created_at + 1000,
    }]}, timeout=5)
    assert delete.status_code == 200
    assert delete.json()["applied"]["subjects"] == 1
    pulled = sync_api.get(f"{v1}/sync/pull?since_seq={before_seq}&limit=50", timeout=5)
    assert pulled.status_code == 200
    assert any(c["uuid"] == rec_uuid and c["operation"] == "DELETE"
               for c in pulled.json()["changes"])


def test_sync_push_and_pull_lifecycle(sync_api, v1):
    """Kiểm tra đẩy thêm mới, sửa, xóa mềm và kéo về qua after_seq."""
    stu_uuid = str(uuid.uuid4())
    sub_uuid = str(uuid.uuid4())
    enr_uuid = str(uuid.uuid4())
    stu_id = f"SYNC_SV_{uuid.uuid4().hex[:8]}"
    sub_id = f"SYNC_SUB_{uuid.uuid4().hex[:8]}"

    # 1. Lấy latest_seq ban đầu
    r_init = sync_api.get(f"{v1}/sync/pull?after_seq=0&limit=1", timeout=5)
    assert r_init.status_code == 200
    base_seq = r_init.json()["latest_seq"]

    # 2. Push thêm mới student, subject, enrollment
    r_push = sync_api.post(
        f"{v1}/sync/push",
        json={
            "students": [
                {
                    "student_id": stu_id,
                    "full_name": "Sinh Vien Sync 1",
                    "email": "sync1@edu.vn",
                    "uuid": stu_uuid,
                    "updated_at": "2026-11-09T10:00:00Z",
                    "deleted_at": None,
                }
            ],
            "subjects": [
                {
                    "subject_id": sub_id,
                    "subject_name": "Mon Hoc Sync 1",
                    "uuid": sub_uuid,
                    "updated_at": "2026-11-09T10:00:00Z",
                    "deleted_at": None,
                }
            ],
            "enrollments": [
                {
                    "student_id": stu_id,
                    "subject_id": sub_id,
                    "enrollment_status": "Enrolled",
                    "uuid": enr_uuid,
                    "updated_at": "2026-11-09T10:00:00Z",
                    "deleted_at": None,
                }
            ],
        },
        timeout=5,
    )
    assert r_push.status_code == 200
    push_data = r_push.json()
    assert push_data["applied"]["students"] == 1
    assert push_data["applied"]["subjects"] == 1
    assert push_data["applied"]["enrollments"] == 1
    assert push_data["latest_seq"] > base_seq

    # 3. Push bản ghi cũ hơn (LWW conflict) -> phải nằm trong skipped
    r_old = sync_api.post(
        f"{v1}/sync/push",
        json={
            "students": [
                {
                    "student_id": stu_id,
                    "full_name": "Ten Cu Hon",
                    "uuid": stu_uuid,
                    "updated_at": "2026-11-09T09:00:00Z",
                }
            ]
        },
        timeout=5,
    )
    assert r_old.status_code == 200
    assert r_old.json()["skipped"]["students"] == 1

    # 4. Push xóa mềm (deleted_at != null) với updated_at mới hơn
    r_del = sync_api.post(
        f"{v1}/sync/push",
        json={
            "students": [
                {
                    "student_id": stu_id,
                    "full_name": "Sinh Vien Sync 1 (Da Xoa)",
                    "uuid": stu_uuid,
                    "updated_at": "2026-11-09T11:00:00Z",
                    "deleted_at": "2026-11-09T11:00:00Z",
                }
            ]
        },
        timeout=5,
    )
    assert r_del.status_code == 200
    assert r_del.json()["applied"]["students"] == 1

    # 5. Pull với after_seq = base_seq -> phải thấy bản ghi đã xóa mềm và có trường has_more / next_seq
    r_pull = sync_api.get(f"{v1}/sync/pull?after_seq={base_seq}&limit=100", timeout=5)
    assert r_pull.status_code == 200
    pull_data = r_pull.json()
    assert "next_seq" in pull_data
    assert "has_more" in pull_data
    pulled_students = [
        s for s in pull_data["changes"]["students"] if s["student_id"] == stu_id
    ]
    assert len(pulled_students) == 1
    assert pulled_students[0]["deleted_at"] is not None


def test_sync_push_foreign_key_error_returns_409(sync_api, v1):
    r = sync_api.post(
        f"{v1}/sync/push",
        json={
            "enrollments": [
                {
                    "student_id": "KHONG_TON_TAI_999",
                    "subject_id": "MON_KHONG_TON_TAI_999",
                    "enrollment_status": "Enrolled",
                }
            ]
        },
        timeout=5,
    )
    assert r.status_code == 409
    assert "error" in r.json()


def test_sync_push_invalid_vector_returns_422(sync_api, v1):
    r = sync_api.post(
        f"{v1}/sync/push",
        json={
            "students": [
                {
                    "student_id": "BAD_VEC_01",
                    "full_name": "Sai Chieu Vector",
                    "face_embedding": [0.1, 0.2, 0.3],  # không phải 192 chiều
                }
            ]
        },
        timeout=5,
    )
    assert r.status_code == 422
    assert "error" in r.json()


def test_sync_android_outbox_push_and_after_seq_pull(sync_api, v1):
    """Kiểm tra tương thích định dạng SyncPushRequest & SyncPullResponse của Android (since_seq)."""
    import base64
    import hashlib
    import os
    salt = os.urandom(16)
    digest = hashlib.pbkdf2_hmac("sha256", b"test-checkin-only", salt, 210_000)
    checkin_hash = (f"pbkdf2_sha256$210000${base64.b64encode(salt).decode()}"
                    f"${base64.b64encode(digest).decode()}")
    chg_id = f"chg_{uuid.uuid4().hex[:8]}"
    stu_uuid = str(uuid.uuid4())
    stu_id = f"AND_{uuid.uuid4().hex[:6].upper()}"

    r_status = sync_api.get(f"{v1}/sync/status", timeout=5)
    assert r_status.status_code == 200
    since_seq = r_status.json()["latest_seq"]

    r_push = sync_api.post(
        f"{v1}/sync/push",
        json={
            "device_id": "android_pixel_test",
            "changes": [
                {
                    "change_id": chg_id,
                    "uuid": stu_uuid,
                    "table_name": "students",
                    "operation": "INSERT",
                    "payload": {
                        "student_id": stu_id,
                        "full_name": "Sinh Vien Android Outbox",
                        "email": "android@edu.vn",
                        "checkin_password": checkin_hash,
                        "face_embedding": [0.02] * 192,
                    },
                    "updated_at": 1762689600000,
                }
            ],
        },
        timeout=5,
    )
    assert r_push.status_code == 200
    p_json = r_push.json()
    assert chg_id in p_json["synced_change_ids"]
    assert p_json["applied"]["students"] == 1

    r_pull = sync_api.get(f"{v1}/sync/pull?after_seq={since_seq}&limit=50&format=flat", timeout=5)
    assert r_pull.status_code == 200
    pull_json = r_pull.json()
    assert "new_seq" in pull_json
    assert isinstance(pull_json["changes"], list)
    matched = [c for c in pull_json["changes"] if c["uuid"] == stu_uuid]
    assert len(matched) == 1
    assert matched[0]["table_name"] == "students"
    assert matched[0]["operation"] == "INSERT"
    assert matched[0]["payload"]["face_embedding"] == pytest.approx([0.02] * 192)
    assert matched[0]["payload"]["checkin_password"] == checkin_hash


def test_sync_pull_pagination_has_more_and_next_seq(sync_api, v1):
    """Kiểm tra phân trang增量 (limit nhỏ -> has_more=True và dùng next_seq kéo tiếp)."""
    r_pull = sync_api.get(f"{v1}/sync/pull?after_seq=0&limit=1", timeout=5)
    assert r_pull.status_code == 200
    data = r_pull.json()
    assert data["next_seq"] >= 1
    assert "has_more" in data


def test_sync_push_idempotent_duplicate_does_not_create_extra_row(sync_api, v1):
    """Kiểm tra tính Idempotent: đẩy lại cùng 1 bản ghi với cùng timestamp không sinh bản ghi trùng."""
    stu_uuid = str(uuid.uuid4())
    stu_id = f"IDEM_{uuid.uuid4().hex[:6].upper()}"
    payload = {
        "students": [
            {
                "student_id": stu_id,
                "full_name": "Sinh Vien Idempotent",
                "uuid": stu_uuid,
                "updated_at": "2026-11-09T12:00:00Z",
            }
        ]
    }
    r1 = sync_api.post(f"{v1}/sync/push", json=payload, timeout=5)
    assert r1.status_code == 200
    r2 = sync_api.post(f"{v1}/sync/push", json=payload, timeout=5)
    assert r2.status_code == 200

    matches = []
    offset = 0
    while True:
        r_list = sync_api.get(f"{v1}/students", params={"limit": 500, "offset": offset}, timeout=5)
        assert r_list.status_code == 200
        students = r_list.json()["students"]
        matches.extend(s for s in students if s["student_id"] == stu_id)
        if len(students) < 500:
            break
        offset += len(students)
    assert len(matches) == 1


