"""Headless domain tests. No Flask, network, database or device required."""
import importlib.util
from datetime import datetime, timedelta
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location(
    "session_policy", Path(__file__).resolve().parents[2] / "app/session_policy.py")
policy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(policy)


class SessionPolicyTest(unittest.TestCase):
    def test_offset_and_overnight_are_absolute(self):
        start = policy.parse_instant("2026-12-04T23:30:00+07:00")
        end = policy.parse_instant("2026-12-05T01:00:00+07:00")
        policy.validate_interval(start, end)
        self.assertEqual(start, datetime(2026, 12, 4, 16, 30))
        self.assertEqual(end - start, timedelta(minutes=90))

    def test_ambiguous_or_invalid_timestamp_rejected(self):
        for value in [None, 12, "2026-12-04", "2026-12-04T09:00:00", "wrong",
                      "2026-13-04T09:00:00Z"]:
            with self.subTest(value=value), self.assertRaises(ValueError):
                policy.parse_instant(value)

    def test_invalid_interval_rejected(self):
        start = datetime(2026, 12, 4, 10)
        for end in [start, start - timedelta(seconds=1), start + timedelta(days=2)]:
            with self.subTest(end=end), self.assertRaises(ValueError):
                policy.validate_interval(start, end)

    def test_exact_legacy_window_boundaries(self):
        start = datetime(2026, 12, 4, 23)
        end = start + timedelta(hours=2)
        cases = [(-1, "CLOSED"), (0, "ON_TIME"), (900, "ON_TIME"),
                 (901, "WAIT_END"), (7200, "WAIT_END"), (7201, "LATE"),
                 (8100, "LATE"), (8101, "CLOSED")]
        for seconds, result in cases:
            with self.subTest(seconds=seconds):
                self.assertEqual(policy.checkin_window(start + timedelta(seconds=seconds), start, end), result)

    def test_reopen_and_duplicate_retry(self):
        self.assertTrue(policy.transition("DRAFT", "OPEN", 0, 0))
        self.assertTrue(policy.transition("OPEN", "CLOSED", 1, 1))
        self.assertTrue(policy.transition("CLOSED", "OPEN", 2, 2))
        self.assertFalse(policy.transition("OPEN", "OPEN", 3, 2))
        self.assertFalse(policy.transition("CLOSED", "CLOSED", 2, 1))

    def test_stale_mutation_and_draft_close_rejected(self):
        with self.assertRaises(RuntimeError):
            policy.transition("CLOSED", "OPEN", 4, 2)
        with self.assertRaises(ValueError):
            policy.transition("DRAFT", "CLOSED", 0, 0)
        for target in ["DRAFT", "deleted", None]:
            with self.subTest(target=target), self.assertRaises(ValueError):
                policy.transition("OPEN", target, 1, 1)

    def test_manual_correction_requires_status_reason_and_version(self):
        valid = {"status": "ON_TIME", "reason": "  Corrected from source record  ", "expected_version": 0}
        self.assertEqual(policy.validate_correction(valid), "Corrected from source record")
        for field, values in {"status": ["IRIS", "PRESENT", None, []],
                              "reason": [None, "", "  ", "x" * 1001, "bad\x00reason"],
                              "expected_version": [True, -1, "1", None]}.items():
            for value in values:
                with self.subTest(field=field, value=value), self.assertRaises(ValueError):
                    policy.validate_correction({**valid, field: value})


if __name__ == "__main__":
    unittest.main()
