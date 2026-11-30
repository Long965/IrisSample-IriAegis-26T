import base64
import hashlib
import sys
import uuid
from pathlib import Path
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app.student_photos import decode_photo, encode_photo, MAX_PHOTO_BYTES
from app.models import Student
from app.repositories.sync_repository import SyncRepository


def fixture_photo():
    data = (Path(__file__).parent / "fixtures" / "avatar_2x2.jpg").read_bytes()
    return data, encode_photo(data)


def test_avatar_round_trip_and_private_serialization():
    data, fields = fixture_photo()
    assert decode_photo(fields["photo_base64"], fields["photo_sha256"]) == data
    student = Student(student_id="PHOTO", photo_data=data)
    assert "photo_base64" not in student.to_dict()
    assert "photo_data" not in student.to_dict()
    assert student.to_dict(include_photo=True)["photo_sha256"] == fields["photo_sha256"]


@pytest.mark.parametrize("raw", [b"not-an-image", b"\xff\xd8\xff\xd9", b"x" * (MAX_PHOTO_BYTES + 1)])
def test_invalid_or_oversized_avatars_are_rejected(raw):
    with pytest.raises(ValueError):
        decode_photo(base64.b64encode(raw).decode(), hashlib.sha256(raw).hexdigest())


def test_wrong_digest_cannot_replace_an_avatar():
    _, fields = fixture_photo()
    with pytest.raises(ValueError):
        decode_photo(fields["photo_base64"], "0" * 64)


def test_photo_removal_is_distinct_from_a_metadata_only_patch():
    data, fields = fixture_photo()
    student = Student(student_id="PHOTO", photo_data=data, face_embedding=[0.05] * 192)
    SyncRepository._apply_fields("students", student, {"full_name": "Updated Name"})
    assert student.photo_data == data
    SyncRepository._apply_fields("students", student, {"photo_base64": None, "photo_sha256": None})
    assert student.photo_data is None
    assert student.full_name == "Updated Name"
    assert student.face_embedding == [0.05] * 192
    assert student.to_dict(include_photo=True)["photo_base64"] is None
    assert student.to_dict(include_photo=True).get("photo_deleted") is True
    SyncRepository._apply_fields("students", student, {"phone": "0912345678"})
    assert student.to_dict(include_photo=True).get("photo_deleted") is True
    SyncRepository._apply_fields("students", student, fields)
    assert student.photo_data == data
    assert student.to_dict(include_photo=True).get("photo_deleted") is False


@pytest.mark.parametrize("removed", [False, True])
def test_late_media_backfill_preserves_newer_avatar_and_metadata(removed):
    from datetime import datetime, timedelta
    data, fields = fixture_photo()
    stamp = datetime(2026, 11, 29)
    student = Student(student_id="PHOTO", photo_data=None if removed else data,
                      photo_deleted=removed, full_name="Current", updated_at=stamp,
                      face_embedding=[0.05] * 192)
    SyncRepository._apply_fields("students", student, {
        "media_backfill": True, "full_name": "Stale", "face_embedding": [0.1] * 192,
        **fields}, incoming_updated_at=stamp + timedelta(seconds=1))
    assert student.photo_data == (None if removed else data)
    assert student.photo_deleted is removed
    assert student.updated_at == stamp
    assert student.full_name == "Current"
    assert student.face_embedding == [0.05] * 192
    # Explicit user replacement must still be accepted after deletion.
    SyncRepository._apply_fields("students", student, fields)
    assert student.photo_data == data and student.photo_deleted is False


def test_media_backfill_can_fill_missing_media_without_editing_profile():
    data, fields = fixture_photo()
    student = Student(student_id="PHOTO", full_name="Current", photo_deleted=False)
    SyncRepository._apply_fields("students", student, {
        "media_backfill": True, "full_name": "Stale", **fields})
    assert student.photo_data == data
    assert student.full_name == "Current"


@pytest.mark.parametrize("fields", [
    {"photo_base64": None, "photo_sha256": "0" * 64},
    {"photo_base64": None},
    {"photo_sha256": None},
    {"photo_sha256": "0" * 64},
])
def test_partial_photo_fields_cannot_clear_or_replace_stored_bytes(fields):
    data, _ = fixture_photo()
    student = Student(student_id="PHOTO", photo_data=data)
    with pytest.raises(ValueError):
        SyncRepository._apply_fields("students", student, fields)
    assert student.photo_data == data


@pytest.mark.api
@pytest.mark.parametrize("outbox", [False, True])
def test_late_recovery_upload_cannot_undo_a_committed_removal(sync_api, v1, outbox):
    _, fields = fixture_photo()
    record_uuid = str(uuid.uuid4())
    sid = "PHOTORACE" + uuid.uuid4().hex[:12]
    def push(payload):
        row = {"uuid": record_uuid, "student_id": sid, **payload}
        body = {"students": [row]}
        if outbox:
            body = {"changes": [{"change_id": str(uuid.uuid4()), "uuid": record_uuid,
                                "table_name": "students", "operation": "UPDATE", "payload": row}]}
        response = sync_api.post(f"{v1}/sync/push", json=body, timeout=15)
        assert response.status_code == 200 and not response.json().get("failed_uuids")
    push({"full_name": "Current", **fields})
    push({"photo_base64": None, "photo_sha256": None})
    response = sync_api.get(f"{v1}/sync/pull?after_seq=0&limit=500&format=flat", timeout=15)
    before = next(x for x in response.json()["changes"] if x["uuid"] == record_uuid)
    # Represents a recovery queued from an older snapshot, arriving after deletion.
    push({"media_backfill": True, "full_name": "Stale", **fields})
    response = sync_api.get(f"{v1}/sync/pull?after_seq=0&limit=500&format=flat", timeout=15)
    after = next(x for x in response.json()["changes"] if x["uuid"] == record_uuid)
    assert after["payload"]["photo_base64"] is None
    assert after["payload"]["photo_deleted"] is True
    assert after["payload"]["full_name"] == "Current"
    assert after["updated_at"] == before["updated_at"]
    push(fields)
    response = sync_api.get(f"{v1}/sync/pull?after_seq=0&limit=500&format=flat", timeout=15)
    after = next(x for x in response.json()["changes"] if x["uuid"] == record_uuid)
    assert after["payload"]["photo_sha256"] == fields["photo_sha256"]
    assert after["payload"]["photo_deleted"] is False


@pytest.mark.api
def test_avatar_push_pull_is_authenticated_scoped_and_preserves_vector(sync_api, api, v1):
    _, fields = fixture_photo()
    suffix = uuid.uuid4().hex[:12]
    record_uuid, sid = str(uuid.uuid4()), "PHOTO" + suffix
    row = {"student_id": sid, "full_name": "Avatar QA", "uuid": record_uuid,
           "face_embedding": [0.05] * 192, **fields}
    response = sync_api.post(f"{v1}/sync/push", json={"students": [row]}, timeout=15)
    assert response.status_code == 200 and not response.json().get("failed_uuids")
    def pulled():
        response = sync_api.get(f"{v1}/sync/pull?after_seq=0&limit=500&format=flat", timeout=15)
        assert response.status_code == 200
        return next(x["payload"] for x in response.json()["changes"] if x["uuid"] == record_uuid)
    received = pulled()
    assert received["photo_base64"] == fields["photo_base64"]
    assert received["photo_sha256"] == fields["photo_sha256"]
    assert received["face_embedding"] == pytest.approx([0.05] * 192)
    metadata = {"student_id": sid, "uuid": record_uuid, "full_name": "Avatar Renamed"}
    response = sync_api.post(f"{v1}/sync/push", json={"students": [metadata]}, timeout=15)
    assert response.status_code == 200 and not response.json().get("failed_uuids")
    assert pulled()["photo_sha256"] == fields["photo_sha256"]
    wrong = {"student_id": sid, "uuid": record_uuid, **fields, "photo_sha256": "0" * 64}
    response = sync_api.post(f"{v1}/sync/push", json={"students": [wrong]}, timeout=15)
    assert response.status_code == 422 or record_uuid in response.json().get("failed_uuids", [])
    assert pulled()["photo_sha256"] == fields["photo_sha256"]
    removal = {"student_id": sid, "uuid": record_uuid, "photo_base64": None, "photo_sha256": None}
    response = sync_api.post(f"{v1}/sync/push", json={"students": [removal]}, timeout=15)
    assert response.status_code == 200 and not response.json().get("failed_uuids")
    removed = pulled()
    assert removed["photo_base64"] is None and removed["photo_sha256"] is None
    assert removed.get("photo_deleted") is True
    assert removed["face_embedding"] == pytest.approx([0.05] * 192)
    assert removed["full_name"] == "Avatar Renamed"
    assert api.get(f"{v1}/sync/pull", timeout=15).status_code == 401
    lecturer = api.post(f"{v1}/auth/login", json={"email": "lecturer@hkdn.edu.vn", "password": "lecturer123"}, timeout=15)
    assert lecturer.status_code == 200
    response = api.get(f"{v1}/sync/pull?after_seq=0&limit=500", headers={"Authorization": "Bearer " + lecturer.json()["access_token"]}, timeout=15)
    assert response.status_code == 200
    assert all(x["student_id"] != sid for x in response.json()["changes"]["students"])


@pytest.mark.api
def test_lecturer_receives_authorized_avatar_in_student_and_enrollment_payload(sync_api, api, v1):
    _, fields = fixture_photo()
    suffix = uuid.uuid4().hex[:12]
    student_uuid, enrollment_uuid = str(uuid.uuid4()), str(uuid.uuid4())
    sid, course = "PHOTOTEACHER" + suffix, "PHOTOCOURSE" + suffix
    response = sync_api.post(f"{v1}/sync/push", json={
        "subjects": [{"uuid": str(uuid.uuid4()), "subject_id": course,
                      "subject_name": "Photo scope QA", "instructor_id": "ADM_001",
                      "created_by": "SADM_001"}],
        "students": [{"uuid": student_uuid, "student_id": sid, "full_name": "Photo Student", **fields}],
        "enrollments": [{"uuid": enrollment_uuid, "student_id": sid, "subject_id": course}],
    }, timeout=15)
    assert response.status_code == 200 and not response.json().get("failed_uuids")
    lecturer = api.post(f"{v1}/auth/login", json={
        "email": "lecturer@hkdn.edu.vn", "password": "lecturer123"}, timeout=15)
    assert lecturer.status_code == 200
    response = api.get(f"{v1}/sync/pull?after_seq=0&limit=500&format=flat", headers={
        "Authorization": "Bearer " + lecturer.json()["access_token"]}, timeout=15)
    assert response.status_code == 200
    changes = response.json()["changes"]
    student = next(row["payload"] for row in changes if row["uuid"] == student_uuid)
    enrollment = next(row["payload"] for row in changes if row["uuid"] == enrollment_uuid)
    assert student["photo_sha256"] == fields["photo_sha256"]
    assert student["photo_base64"] == fields["photo_base64"]
    assert enrollment["student"]["photo_sha256"] == fields["photo_sha256"]
    assert enrollment["student"]["photo_base64"] == fields["photo_base64"]
