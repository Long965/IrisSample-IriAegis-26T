import importlib.util
from pathlib import Path

module_path = Path(__file__).resolve().parents[1] / "app" / "csv_validation.py"
spec = importlib.util.spec_from_file_location("csv_validation", module_path)
csv_validation = importlib.util.module_from_spec(spec)
spec.loader.exec_module(csv_validation)
required_csv_columns = csv_validation.required_csv_columns
valid_contact = csv_validation.valid_contact
valid_time_slot = csv_validation.valid_time_slot


def test_entity_headers_use_their_own_ids():
    required_csv_columns("students", ["student_id", "full_name"])
    required_csv_columns("subjects", ["subject_id", "subject_name"])
    required_csv_columns("admin", ["email", "full_name", "admin_code"])

    for import_type, columns in (
        ("students", ["admin_id", "full_name"]),
        ("subjects", ["student_id", "subject_name"]),
        ("admin", ["student_id", "full_name"]),
    ):
        try:
            required_csv_columns(import_type, columns)
        except ValueError:
            pass
        else:
            raise AssertionError(f"{import_type} accepted columns for another entity")


def test_contact_formats():
    assert valid_contact({"email": "a@example.com", "phone": "0912345678"})
    assert not valid_contact({"email": "bad-email", "phone": "0912345678"})
    assert not valid_contact({"email": "a@example.com", "phone": "123"})


def test_subject_time_slot():
    assert valid_time_slot("Thứ 2 - 7:00 đến 9:00")
    assert valid_time_slot(None)
    assert not valid_time_slot("Thứ 9 - 7:00 đến 9:00")
    assert not valid_time_slot("Thứ 2 - 25:00 đến 9:00")
    assert not valid_time_slot("Thứ 2 - 9:00 đến 7:00")
