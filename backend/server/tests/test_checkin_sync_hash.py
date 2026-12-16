import hashlib
import unittest

from app.auth import hash_password
from app.models import Student
from app.repositories.sync_repository import SyncRepository


class CheckinSyncHashTest(unittest.TestCase):
    def test_push_and_pull_preserve_both_formats(self):
        password = "test-checkin-only"
        salt = bytes(range(16))
        digest = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 600_000)
        for encoded in (
            hash_password(password),
            f"$checkin$1$600000${salt.hex()}${digest.hex()}",
        ):
            with self.subTest(format=encoded.split("$", 2)[:2]):
                student = Student()
                SyncRepository._apply_fields(
                    "students", student, {"student_id": "TV4", "checkin_password": encoded}, is_new=True
                )
                self.assertEqual(student.to_dict(include_checkin_password=True)["checkin_password"], encoded)
                self.assertNotIn("checkin_password", student.to_dict())

    def test_invalid_values_cannot_overwrite_or_be_pulled(self):
        original = hash_password("test-checkin-only")
        student = Student(student_id="TV4", uuid="test-uuid", checkin_password=original)
        for invalid in ("raw-password", "$checkin$broken", "pbkdf2_sha256$broken", 123, None):
            with self.assertRaises(ValueError):
                SyncRepository._apply_fields("students", student, {"checkin_password": invalid})
            self.assertEqual(student.checkin_password, original)
        student.checkin_password = "raw-password"
        self.assertNotIn("checkin_password", student.to_dict(include_checkin_password=True))


class CheckinNoDoubleHashTest(unittest.TestCase):
    def test_client_hash_is_kept_and_raw_password_is_hashed(self):
        from app.auth import hash_checkin_password_if_needed, verify_password

        salt = bytes(range(16))
        digest = hashlib.pbkdf2_hmac("sha256", b"test-checkin-only", salt, 600_000)
        client_hash = f"$checkin$1$600000${salt.hex()}${digest.hex()}"
        self.assertEqual(hash_checkin_password_if_needed(client_hash), client_hash)

        legacy = hash_password("test-checkin-only")
        self.assertEqual(hash_checkin_password_if_needed(legacy), legacy)

        hashed_raw = hash_checkin_password_if_needed("test-checkin-only")
        self.assertTrue(hashed_raw.startswith("pbkdf2_sha256$"))
        self.assertTrue(verify_password("test-checkin-only", hashed_raw))
