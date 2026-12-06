"""Sample seeding must never write outside the dedicated test database."""
from itertools import count
import secrets

import pytest
import sqlalchemy as sa


@pytest.mark.parametrize("url", [
    "sqlite:///:memory:",
    "postgresql://synthetic:synthetic@localhost/iris_phase1_test",
    "postgresql://synthetic:synthetic@iris-upgrade-test-db/attendance_server",
])
def test_seed_rejects_other_database_before_querying(monkeypatch, url):
    monkeypatch.setenv("DATABASE_URL", "sqlite:///:memory:")
    monkeypatch.setenv("SECRET_KEY", secrets.token_hex(32))
    from app import create_app, db
    from seed_admin import seed_default_admins
    app = create_app()
    with app.app_context():
        # Exercise the bound-engine URL policy without requiring a PostgreSQL
        # driver or contacting a PostgreSQL server on this headless machine.
        monkeypatch.setattr(db.engine, "url", sa.engine.make_url(url))
        # Any connection here is a regression, including a failed DNS/SQL query.
        def unexpected_connection(*args, **kwargs):
            pytest.fail("Seeder attempted a database connection before refusal")
        monkeypatch.setattr(db.engine, "connect", unexpected_connection)
        with pytest.raises(RuntimeError, match="dedicated test database"):
            seed_default_admins()


def test_seed_guard_accepts_only_dedicated_postgresql_target(monkeypatch):
    monkeypatch.setenv("DATABASE_URL", "sqlite:///:memory:")
    monkeypatch.setenv("SECRET_KEY", secrets.token_hex(32))
    from app import create_app, db
    from seed_admin import _require_isolated_test_database
    with create_app().app_context():
        monkeypatch.setattr(db.engine, "url", sa.engine.make_url(
            "postgresql://synthetic:synthetic@iris-upgrade-test-db/iris_phase1_test"))
        _require_isolated_test_database()


def test_seed_cli_refuses_application_database(monkeypatch):
    monkeypatch.setenv("DATABASE_URL", "sqlite:///:memory:")
    monkeypatch.setenv("SECRET_KEY", secrets.token_hex(32))
    from app import create_app
    result = create_app().test_cli_runner().invoke(args=["seed-admin"])
    assert result.exit_code != 0
    assert isinstance(result.exception, RuntimeError)
    assert "dedicated test database" in str(result.exception)


@pytest.fixture
def seed_database(monkeypatch):
    monkeypatch.setenv("DATABASE_URL", "sqlite:///:memory:")
    monkeypatch.setenv("SECRET_KEY", secrets.token_hex(32))
    from app import create_app, db
    import seed_admin
    app = create_app()
    with app.app_context():
        sequence = count(1)
        def initialize(connection, _):
            connection.create_function("nextval", 1, lambda _: next(sequence))
        sa.event.listen(db.engine, "connect", initialize)
        db.create_all()
        # Persistence is exercised in ephemeral SQLite; PostgreSQL target guard
        # has separate rejection coverage above. No external DB is contacted.
        monkeypatch.setattr(seed_admin, "_require_isolated_test_database", lambda: None,
                            raising=False)
        yield seed_admin
        db.session.remove()
        db.engine.dispose()


def test_seed_creates_test_accounts_without_printing_credentials(seed_database, capsys):
    from app.auth import verify_password
    from app.models import Admin
    seed_database.seed_default_admins()
    assert Admin.query.count() == 2
    for item in seed_database.DEFAULT_ADMINS:
        admin = Admin.query.filter_by(admin_id=item["admin_id"]).one()
        assert verify_password(item["raw_password"], admin.password)
    output = capsys.readouterr().out
    assert all(item["raw_password"] not in output and item["email"] not in output
               for item in seed_database.DEFAULT_ADMINS)


@pytest.mark.parametrize("collision", ["admin_id", "email"])
def test_seed_never_resets_promotes_or_revives_existing_account(seed_database, collision):
    from datetime import datetime
    from app import db
    from app.models import Admin
    item = seed_database.DEFAULT_ADMINS[0]
    admin = Admin(admin_id=item["admin_id"] if collision == "admin_id" else "other-id",
                  email=item["email"] if collision == "email" else "existing@example.invalid",
                  password="synthetic-existing-hash", full_name="Existing account",
                  role="ADMIN", is_active=False, auth_version=9,
                  deleted_at=datetime(2020, 1, 1))
    db.session.add(admin)
    db.session.commit()
    before = (admin.password, admin.role, admin.full_name, admin.deleted_at,
              admin.is_active, admin.auth_version, admin.updated_at)
    seed_database.seed_default_admins()
    db.session.refresh(admin)
    assert (admin.password, admin.role, admin.full_name, admin.deleted_at,
            admin.is_active, admin.auth_version, admin.updated_at) == before
