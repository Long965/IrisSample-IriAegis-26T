"""Deployment policy checks; no Docker engine, Redis or external DB is used."""
from pathlib import Path
import hashlib
import os
import secrets
import shutil
import subprocess

import pytest
import yaml


BACKEND = Path(__file__).resolve().parents[3]


def test_redis_is_private_and_both_clients_require_credentials():
    compose = yaml.safe_load((BACKEND / "docker-compose.yml").read_text(encoding="utf-8"))
    services = compose["services"]
    redis = services["redis"]
    assert not redis.get("ports"), "Redis must not publish a host port"
    assert compose["networks"]["queue"]["internal"] is True
    assert redis["networks"] == ["queue"]
    assert "${REDIS_PASSWORD:?" in redis["environment"]["REDIS_PASSWORD"]
    for name in ("api", "worker"):
        assert "queue" in services[name]["networks"]
        assert "REDIS_URL=${REDIS_URL:?" in "\n".join(services[name]["environment"])
    assert "REDISCLI_AUTH" in " ".join(redis["healthcheck"]["test"])


@pytest.fixture
def shell():
    git_shell = Path("C:/Program Files/Git/bin/sh.exe")
    executable = str(git_shell) if git_shell.exists() else shutil.which("sh")
    if not executable:
        pytest.skip("POSIX shell unavailable; Redis startup script NOT RUN")
    return executable


@pytest.mark.parametrize("password", [None, ""])
def test_redis_startup_fails_closed_without_password(shell, tmp_path, password):
    env = dict(os.environ)
    env.pop("REDIS_PASSWORD", None)
    if password is not None:
        env["REDIS_PASSWORD"] = password
    result = subprocess.run(
        [shell, (BACKEND / "redis/start.sh").as_posix()], env=env,
        cwd=tmp_path, text=True, capture_output=True, timeout=10,
    )
    assert result.returncode != 0
    assert "REDIS_PASSWORD" in result.stderr


def test_redis_startup_hashes_password_and_disables_anonymous_access(shell, tmp_path):
    # Synthetic password, including shell/config metacharacters, must stay data.
    password = secrets.token_hex(32) + '\n";$()'
    stub = tmp_path / "redis-server"
    stub.write_text('#!/bin/sh\ncat "$1"\nprintf "\\nENV=%s\\n" "${REDIS_PASSWORD-unset}"\n', encoding="utf-8")
    stub.chmod(0o755)
    env = dict(os.environ, REDIS_PASSWORD=password)
    setup = 'p="$1"; command -v cygpath >/dev/null && p=$(cygpath -u "$p"); PATH="$p:$PATH"; TMPDIR="$p"; export PATH TMPDIR; exec sh "$2"'
    result = subprocess.run(
        [shell, "-c", setup, "redis-policy-test", tmp_path.as_posix(), (BACKEND / "redis/start.sh").as_posix()],
        env=env, cwd=tmp_path, text=True, capture_output=True, timeout=10,
    )
    assert result.returncode == 0, "Redis startup helper failed (output withheld)"
    assert password not in result.stdout + result.stderr
    assert "user default off" in result.stdout
    assert "user attendance on #" + hashlib.sha256(password.encode()).hexdigest() in result.stdout
    assert "-config -acl -module -debug -shutdown -replicaof -slaveof -flushall -flushdb" in result.stdout
    assert "ENV=unset" in result.stdout
