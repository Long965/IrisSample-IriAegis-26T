"""Validate effective Compose modes without starting an engine or services."""
import json
import os
from pathlib import Path
import shutil
import subprocess

import pytest


BACKEND = Path(__file__).resolve().parents[3]


def compose_config(*files):
    docker = shutil.which("docker")
    if not docker:
        pytest.skip("Docker CLI unavailable; effective Compose validation NOT RUN")
    # Use only checked-in placeholders, never an operator's environment secrets.
    env = dict(os.environ)
    for name in (
        "POSTGRES_USER", "POSTGRES_PASSWORD", "POSTGRES_DB", "DATABASE_URL",
        "REDIS_PASSWORD", "REDIS_URL", "SECRET_KEY", "MAX_REQUEST_BYTES",
        "BREVO_SMTP_LOGIN", "BREVO_SMTP_KEY", "BREVO_SENDER_EMAIL", "DEV_API_BIND",
    ):
        env.pop(name, None)
    args = [docker, "compose", "--env-file", ".env.example"]
    for file in files:
        args.extend(["-f", file])
    result = subprocess.run(
        args + ["config", "--format", "json"], cwd=BACKEND,
        env=env, capture_output=True, text=True, timeout=30,
    )
    assert result.returncode == 0, "Compose config validation failed; output withheld"
    return json.loads(result.stdout)


def test_default_deployment_has_no_database_or_public_plaintext_listener():
    services = compose_config("docker-compose.yml")["services"]
    assert not services["postgres"].get("ports")
    assert not services["redis"].get("ports")
    ports = services["api"]["ports"]
    assert len(ports) == 1
    assert ports[0]["host_ip"] == "127.0.0.1"
    assert ports[0]["target"] == 5000


def test_default_deployment_runs_image_code_without_reload_or_test_database():
    services = compose_config("docker-compose.yml")["services"]
    assert "--reload" not in services["api"]["command"]
    for name in ("api", "worker"):
        assert not any(v["target"] == "/app" for v in services[name].get("volumes", []))
        assert not any(k.startswith("TEST_") for k in services[name]["environment"])


def test_development_override_is_explicit_and_keeps_datastores_private():
    services = compose_config("docker-compose.yml", "docker-compose.dev.yml")["services"]
    assert "--reload" in services["api"]["command"]
    for name in ("api", "worker"):
        assert any(v["target"] == "/app" for v in services[name]["volumes"])
    assert services["postgres"]["ports"][0]["host_ip"] == "127.0.0.1"
    assert services["api"]["ports"][0]["host_ip"] == "127.0.0.1"
    assert not services["redis"].get("ports")
