"""Execute the additive audit DDL in memory; not a PostgreSQL migration verdict."""
from importlib.util import module_from_spec, spec_from_file_location
from pathlib import Path

import pytest
import sqlalchemy as sa
from alembic.migration import MigrationContext
from alembic.operations import Operations


def test_audit_upgrade_preserves_existing_data_and_matches_model(monkeypatch):
    from app.models import AuditEvent
    path = Path(__file__).resolve().parents[2] / "migrations/versions/20261204_audit_events.py"
    spec = spec_from_file_location("audit_migration", path)
    migration = module_from_spec(spec)
    spec.loader.exec_module(migration)
    assert migration.down_revision == "20261204_admin_lifecycle"
    engine = sa.create_engine("sqlite:///:memory:")
    try:
        with engine.begin() as connection:
            connection.execute(sa.text("CREATE TABLE sentinel (value INTEGER NOT NULL)"))
            connection.execute(sa.text("INSERT INTO sentinel VALUES (26)"))
            monkeypatch.setattr(migration, "op", Operations(MigrationContext.configure(connection)))
            migration.upgrade()
            inspector = sa.inspect(connection)
            columns = inspector.get_columns("audit_events")
            assert {c["name"] for c in columns} == set(AuditEvent.__table__.columns.keys())
            for column in columns:
                expected = AuditEvent.__table__.columns[column["name"]]
                assert column["nullable"] == expected.nullable
                assert str(column["type"]) == str(expected.type)
            assert inspector.get_pk_constraint("audit_events")["constrained_columns"] == ["event_id"]
            assert {i["name"]: i["column_names"] for i in inspector.get_indexes("audit_events")} == {
                i.name: [c.name for c in i.columns] for i in AuditEvent.__table__.indexes}
            assert connection.execute(sa.text("SELECT value FROM sentinel")).scalar_one() == 26
            with pytest.raises(RuntimeError, match="explicitly reviewed rollback"):
                migration.downgrade()
            assert "audit_events" in sa.inspect(connection).get_table_names()
    finally:
        engine.dispose()
