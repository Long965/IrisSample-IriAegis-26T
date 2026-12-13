import io
import os
from pathlib import Path
from uuid import uuid4

import pytest
from PIL import Image

from app import create_app, db
from app.auth import create_jwt_token, is_sync_checkin_hash, verify_password
from app.face_recognition import FaceUnavailable, matches
from app.models import Admin, CheckinHistory, Enrollment, Student, StudentFace512, Subject


@pytest.fixture
def online_api(monkeypatch):
    database_url = os.getenv("IRIS_FACE_TEST_DB_URL")
    if not database_url:
        pytest.skip("Set IRIS_FACE_TEST_DB_URL to a migrated, isolated PostgreSQL database")
    monkeypatch.setenv("DATABASE_URL", database_url)
    monkeypatch.setenv("SECRET_KEY", "test-only-iris-face-secret")
    app = create_app()
    suffix = uuid4().hex[:10]
    teacher = "FACE_TEACHER_" + suffix
    subject = "FACE_SUBJECT_" + suffix
    with app.app_context():
        db.session.add(Admin(admin_id=teacher, email=teacher + "@example.invalid",
                             full_name="QA teacher", password="test-only", role="ADMIN"))
        db.session.flush()
        db.session.add_all([
            Subject(subject_id=subject, subject_name="QA class", instructor_id=teacher),
            Subject(subject_id=subject + "_OTHER", subject_name="Other QA class"),
        ])
        db.session.commit()
        token = create_jwt_token(teacher, teacher + "@example.invalid", "ADMIN")
    try:
        yield app, app.test_client(), subject, {"Authorization": "Bearer " + token}
    finally:
        with app.app_context():
            Student.query.filter(Student.student_id.startswith(subject + "_", autoescape=True)).delete(
                synchronize_session=False)
            Subject.query.filter(Subject.subject_id.in_((subject, subject + "_OTHER"))).delete(
                synchronize_session=False)
            Admin.query.filter_by(admin_id=teacher).delete()
            db.session.commit()


def _image(color=(255, 0, 0)):
    buf = io.BytesIO()
    Image.new("RGB", (72, 72), color).save(buf, "PNG")
    buf.seek(0)
    return buf, "test.png"


class _RecordedModel:
    def __init__(self, dimension):
        self.dimension = dimension
        self.sha256 = "a" * 64

    def extract(self, image):
        vector = [0.0] * self.dimension
        vector[0 if image.getpixel((0, 0))[0] > 100 else 1] = 1.0
        return vector, image


def _register(client, headers, subject, student, photo, password="1357"):
    return client.post("/api/v1/students", headers=headers, data={
        "student_id": student, "subject_id": subject, "full_name": "Sinh viên QA",
        "checkin_password": password, "photo": photo,
    })


def _checkin(client, headers, subject, student, photo, checkin_uuid=None, date="2026-11-30"):
    return client.post("/api/v1/attendance/face", headers=headers, data={
        "student_id": student, "subject_id": subject, "uuid": checkin_uuid or str(uuid4()),
        "checkin_date": date, "checkin_time": "08:15:00", "image": photo,
    })


@pytest.mark.parametrize("dimension", [192, 512])
def test_register_checkin_and_sync(online_api, monkeypatch, dimension):
    app, client, subject, headers = online_api
    student_id = subject + "_SV"
    model = _RecordedModel(dimension)
    monkeypatch.setenv("FACE_ENROLL_DIMENSION", str(dimension))
    monkeypatch.setenv("FACE_MATCH_THRESHOLD_512", "0.75")
    requested_models = []

    def model_for(size):
        requested_models.append(size)
        assert size == dimension
        return model

    monkeypatch.setattr("app.routes.get_model", model_for)
    response = _register(client, headers, subject, student_id, _image())
    assert response.status_code == 201, response.get_json()
    assert response.get_json()["student_id"] == student_id
    assert "checkin_password" not in response.get_json()
    assert "face_embedding" not in response.get_json()
    assert _register(client, headers, subject, student_id, _image()).status_code == 409
    assert _register(client, headers, subject + "_OTHER", student_id + "_OTHER", _image()).status_code == 403
    assert _register(client, headers, subject, student_id + "_BAD", _image(), "").status_code == 422

    # Existing enrollments select their original model after the default changes.
    monkeypatch.setenv("FACE_ENROLL_DIMENSION", str(512 if dimension == 192 else 192))
    assert _checkin(client, headers, subject, student_id, _image((0, 255, 0))).status_code == 422
    assert _checkin(client, headers, subject, student_id, _image(), date="2026-02-30").status_code == 400
    uuid = str(uuid4())
    first = _checkin(client, headers, subject, student_id, _image(), uuid)
    assert first.status_code == 201, first.get_json()
    assert first.get_json()["matched"] is True
    for request_uuid in (uuid, str(uuid4())):
        duplicate = _checkin(client, headers, subject, student_id, _image(), request_uuid)
        assert duplicate.status_code == 200 and duplicate.get_json()["uuid"] == uuid
    assert _checkin(client, headers, subject, student_id, _image((0, 255, 0)), uuid).status_code == 422
    assert requested_models == [dimension] * 6

    pull = client.get("/api/v1/sync/pull?format=flat&after_seq=0&limit=500", headers=headers)
    assert pull.status_code == 200
    student_payload, = [change["payload"] for change in pull.get_json()["changes"]
                        if change["table_name"] == "students" and change["payload"]["student_id"] == student_id]
    assert is_sync_checkin_hash(student_payload["checkin_password"])
    assert verify_password("1357", student_payload["checkin_password"])
    assert (len(student_payload["face_embedding"]) if student_payload["face_embedding"] else 0) == (
        192 if dimension == 192 else 0)
    with app.app_context():
        row = db.session.get(Student, student_id)
        stored_512 = db.session.get(StudentFace512, student_id)
        assert (len(stored_512.embedding) if stored_512 else 0) == (512 if dimension == 512 else 0)
        assert row.photo_data.startswith(b"\xff\xd8")
        assert Enrollment.query.filter_by(student_id=student_id, subject_id=subject).count() == 1
        assert CheckinHistory.query.filter_by(student_id=student_id).count() == 1


def test_create_student_error_codes_follow_openapi(online_api):
    """MOD04-FUNCT-NEW-001/002."""
    app, client, subject, headers = online_api
    student_id = subject + "_CODES"

    def create(**kwargs):
        return client.post("/api/v1/students", headers=headers, **kwargs)

    body = {"student_id": student_id, "full_name": "Sinh viên QA", "subject_id": subject}
    assert create(json=body).status_code == 201
    repeated = create(json=body)
    assert (repeated.status_code, repeated.get_json()["error"]["code"]) == (409, "STUDENT_CONFLICT")
    with app.app_context():
        assert Student.query.filter_by(student_id=student_id).count() == 1

    for invalid in ({"full_name": "Sinh viên QA", "subject_id": subject}, dict(body, student_id="  "),
                    dict(body, student_id=123), dict(body, email="khong-hop-le")):
        response = create(json=invalid)
        assert (response.status_code, response.get_json()["error"]["code"]) == (422, "VALIDATION_ERROR"), invalid

    for broken in (create(data="{", content_type="application/json"), create(data="x", content_type="text/plain")):
        assert (broken.status_code, broken.get_json()["error"]["code"]) == (400, "INVALID_REQUEST")


def test_missing_model_fails_without_creating_profile(online_api, monkeypatch):
    app, client, subject, headers = online_api
    student_id = subject + "_FAIL"
    monkeypatch.setenv("FACE_ENROLL_DIMENSION", "512")

    def offline(_):
        raise FaceUnavailable("Test model unavailable")

    monkeypatch.setattr("app.routes.get_model", offline)
    response = _register(client, headers, subject, student_id, _image())
    assert response.status_code == 503
    assert response.get_json()["error"]["code"] == "FACE_SERVICE_UNAVAILABLE"
    with app.app_context():
        assert db.session.get(Student, student_id) is None


def test_real_face_pipeline(online_api, monkeypatch):
    raw = os.getenv("IRIS_FACE_TEST_IMAGE")
    if not raw:
        pytest.skip("Provide a permitted photo of one face for a real inference smoke test")
    dimension = int(os.getenv("FACE_ENROLL_DIMENSION", "192"))
    fixture = Path(raw).read_bytes()
    _, client, subject, headers = online_api
    student = subject + "_REAL_INFERENCE"
    monkeypatch.setenv("FACE_ENROLL_DIMENSION", str(dimension))
    response = _register(client, headers, subject, student, (io.BytesIO(fixture), "face.png"))
    assert response.status_code == 201, response.get_json()
    checkin = _checkin(client, headers, subject, student, (io.BytesIO(fixture), "face.png"))
    assert checkin.status_code == 201 and checkin.get_json()["matched"] is True, checkin.get_json()
    assert _checkin(client, headers, subject, student, _image()).status_code == 422


def test_similarity_rejects_dimensions_and_invalid_values():
    vector = [1.0] * 192
    assert not matches(vector, [1.0] * 512, 192)
    assert not matches(vector, [float("nan")] * 192, 192)
    assert not matches(vector, [0] * 192, 192)
