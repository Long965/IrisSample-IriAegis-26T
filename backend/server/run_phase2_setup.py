"""Retired unsafe Phase 2 setup entry point; retained to fail closed for old callers.

This script formerly migrated the default application database and created seed
accounts before isolating test services. See backend/docs/RUN.md for supported
unit checks and the dedicated upgrade-test environment.
"""


def main():
    raise SystemExit(
        "Retired: run_phase2_setup.py cannot migrate or seed databases. "
        "See backend/docs/RUN.md for isolated test prerequisites and commands."
    )


if __name__ == "__main__":
    main()
