"""In-memory DDL and spec consistency; no live/production migrations or services."""
from importlib.util import spec_from_file_location, module_from_spec
from pathlib import Path
import secrets
import sqlalchemy as sa
from alembic.migration import MigrationContext
from alembic.operations import Operations
import pytest


def test_additive_migration_executes_in_memory_and_retains_history(monkeypatch):
    path=Path(__file__).resolve().parents[2]/"migrations/versions/20261210_student_context_qr.py"
    spec=spec_from_file_location("qr_migration",path);migration=module_from_spec(spec);spec.loader.exec_module(migration)
    assert migration.down_revision=="20261206_upgrade_main"
    engine=sa.create_engine("sqlite:///:memory:")
    try:
        with engine.begin() as connection:
            meta=sa.MetaData()
            for name,key in [("subjects","subject_id"),("attendance_sessions","session_id"),("students","student_id"),("student_accounts","account_id")]:
                sa.Table(name,meta,sa.Column(key,sa.String(255),primary_key=True))
            meta.create_all(connection)
            monkeypatch.setattr(migration,"op",Operations(MigrationContext.configure(connection)))
            migration.upgrade()
            tables=sa.inspect(connection).get_table_names()
            assert all(t in tables for t in ["classroom_contexts","student_qr_exchanges","student_qr_commits"])
            assert "instructor_id" in {c["name"] for c in sa.inspect(connection).get_columns("student_qr_exchanges")}
            with pytest.raises(RuntimeError):migration.downgrade()
    finally:engine.dispose()


def test_served_openapi_merges_existing_routes_and_qr_contract(monkeypatch):
    monkeypatch.setenv("DATABASE_URL","sqlite:///:memory:");monkeypatch.setenv("SECRET_KEY",secrets.token_urlsafe(32))
    from app import create_app
    app=create_app();client=app.test_client()
    r=client.get("/openapi.json");assert r.status_code==200
    spec=r.json
    assert "/api/v1/student/me/qr-check-ins" in spec["paths"]
    assert any("sessions" in p for p in spec["paths"])
    schemas=spec["components"]["schemas"]
    assert "context_contract" in schemas["DynamicQrCapabilities"]["required"]
    for path,item in spec["paths"].items():
        if "qr-check-ins" in path:
            assert item
