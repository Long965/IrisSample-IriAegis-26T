import pytest
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app.models import Student
from app.repositories.sync_repository import _validate_embedding


def test_vectors_are_only_in_opt_in_sync_serialization():
    student = Student(student_id="FACE_CONTRACT", face_embedding=[0.25] * 192)
    assert "face_embedding" not in student.to_dict()
    assert student.to_dict(include_face_embedding=True)["face_embedding"] == [0.25] * 192
    student.face_embedding = None
    assert student.to_dict(include_face_embedding=True)["face_embedding"] is None


@pytest.mark.parametrize("vector", [[], [1.0] * 191, [1.0] * 193, [0.0] * 192,
    [float("nan")] * 192, [float("inf")] * 192, [1e40] * 192, [True] * 192, ["0.1"] * 192])
def test_invalid_vectors_are_rejected(vector):
    with pytest.raises(ValueError):
        _validate_embedding(vector)


def test_valid_vector_keeps_all_components():
    vector = [i / 192 for i in range(192)]
    assert _validate_embedding(vector) == vector
