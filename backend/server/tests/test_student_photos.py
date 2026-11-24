import base64
import hashlib
import sys
import uuid
from pathlib import Path
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app.student_photos import decode_photo, encode_photo, MAX_PHOTO_BYTES
from app.models import Student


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
    wrong = {"student_id": sid, "uuid": record_uuid, **fields, "photo_sha256": "0" * 64}
    response = sync_api.post(f"{v1}/sync/push", json={"students": [wrong]}, timeout=15)
    assert response.status_code == 422 or record_uuid in response.json().get("failed_uuids", [])
    assert pulled()["photo_sha256"] == fields["photo_sha256"]
    assert api.get(f"{v1}/sync/pull", timeout=15).status_code == 401
    lecturer = api.post(f"{v1}/auth/login", json={"email": "lecturer@hkdn.edu.vn", "password": "lecturer123"}, timeout=15)
    assert lecturer.status_code == 200
    response = api.get(f"{v1}/sync/pull?after_seq=0&limit=500", headers={"Authorization": "Bearer " + lecturer.json()["access_token"]}, timeout=15)
    assert response.status_code == 200
    assert all(x["student_id"] != sid for x in response.json()["changes"]["students"])
