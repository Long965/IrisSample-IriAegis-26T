"""App startup/liveness checks without external DB, Redis or devices."""
import secrets

import pytest


@pytest.fixture
def client(monkeypatch):
    monkeypatch.setenv("DATABASE_URL", "sqlite:///:memory:")
    monkeypatch.setenv("SECRET_KEY", secrets.token_hex(32))
    from app import create_app

    app = create_app()
    app.config["TESTING"] = True
    return app.test_client()


@pytest.mark.parametrize("path", ["/health", "/api/v1/health"])
def test_health_is_available_at_startup_without_cli_or_database(client, path):
    response = client.get(path)
    assert response.status_code == 200
    assert response.get_json() == {"status": "healthy"}


def test_health_does_not_accept_mutations(client):
    assert client.post("/health").status_code == 405
