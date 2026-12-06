"""The retired setup entry point must refuse before any external operation."""
from pathlib import Path
import runpy
import subprocess

import psycopg2
import pytest


@pytest.mark.parametrize("target", [
    "postgresql://synthetic:synthetic@localhost/attendance_server",
    "postgresql://synthetic:synthetic@iris-upgrade-test-db/iris_phase1_test",
])
def test_legacy_setup_refuses_before_migration_or_connection(monkeypatch, target):
    monkeypatch.setenv("DATABASE_URL", target)

    def forbidden(*args, **kwargs):
        pytest.fail("Retired setup attempted an external operation")

    monkeypatch.setattr(subprocess, "run", forbidden)
    monkeypatch.setattr(psycopg2, "connect", forbidden)
    script = Path(__file__).resolve().parents[2] / "run_phase2_setup.py"
    with pytest.raises(SystemExit, match="Retired"):
        runpy.run_path(str(script), run_name="__main__")
