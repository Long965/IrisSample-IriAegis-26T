"""Run the legacy HTTP regression only inside the dedicated upgrade test API container.

Usage: docker exec iris-upgrade-test-api python tests/phase1/run_regression.py
Run tests/phase1 separately: its fixtures deliberately clear the isolated database.
"""
import contextlib
import io
import os
import sys
from pathlib import Path
from urllib.parse import urlparse

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))


def main():
    database = os.environ.get("DATABASE_URL", "")
    parsed = urlparse(database)
    if parsed.hostname != "iris-upgrade-test-db" or parsed.path != "/iris_phase1_test":
        raise SystemExit("Refusing to seed or test outside iris-upgrade-test-db/iris_phase1_test")
    os.environ["TEST_DATABASE_URL"] = database
    os.environ["TEST_BASE_URL"] = "http://127.0.0.1:5000"
    from app import create_app
    from seed_admin import seed_default_admins
    # Seed credentials belong exclusively to this test DB; keep them out of evidence logs.
    with create_app().app_context(), contextlib.redirect_stdout(io.StringIO()):
        seed_default_admins()
    import pytest
    return pytest.main(["tests", "--ignore=tests/phase1", "-q", "-p", "no:cacheprovider",
                        "--tb=short", "--junitxml=/tmp/phase1-regression.xml"])


if __name__ == "__main__":
    sys.exit(main())
