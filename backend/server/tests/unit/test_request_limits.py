"""Request bounds through Flask/Werkzeug, without external services."""
import io
import secrets

import pytest
from flask import request


def make_app(monkeypatch, limit="1024"):
    monkeypatch.setenv("DATABASE_URL", "sqlite:///:memory:")
    monkeypatch.setenv("SECRET_KEY", secrets.token_hex(32))
    if limit is None:
        monkeypatch.delenv("MAX_REQUEST_BYTES", raising=False)
    else:
        monkeypatch.setenv("MAX_REQUEST_BYTES", limit)
    from app import create_app

    app = create_app()
    app.config["TESTING"] = True

    @app.post("/_body_probe")
    def body_probe():
        return {"bytes": len(request.get_data())}

    @app.post("/_form_probe")
    def form_probe():
        return {"bytes": len(request.files["file"].read())}

    return app


def assert_too_large(response):
    assert response.status_code == 413
    assert response.is_json
    assert response.get_json()["error"]["code"] == "PAYLOAD_TOO_LARGE"
    assert "private-content" not in response.get_data(as_text=True)


@pytest.mark.parametrize("path", ["/auth/login", "/api/v1/auth/login", "/import/csv", "/api/v1/sync/push"])
def test_oversized_request_rejected_before_auth_or_external_services(monkeypatch, path):
    client = make_app(monkeypatch).test_client()
    assert_too_large(client.post(path, data=b"private-content" * 100))


def test_exact_boundary_accepted_and_next_byte_rejected(monkeypatch):
    client = make_app(monkeypatch).test_client()
    response = client.post("/_body_probe", data=b"x" * 1024)
    assert response.status_code == 200
    assert response.get_json() == {"bytes": 1024}
    assert_too_large(client.post("/_body_probe", data=b"x" * 1025))


def test_multipart_parser_is_bounded(monkeypatch):
    client = make_app(monkeypatch).test_client()
    assert_too_large(client.post("/_form_probe", data={"file": (io.BytesIO(b"x" * 2048), "synthetic.csv")}))
    assert client.post("/_form_probe", data={"file": (io.BytesIO(b"x" * 16), "synthetic.csv")}).status_code == 200


def test_streaming_multipart_without_content_length_is_bounded(monkeypatch):
    from werkzeug.test import EnvironBuilder

    app = make_app(monkeypatch)
    builder = EnvironBuilder(path="/_form_probe", method="POST", data={
        "file": (io.BytesIO(b"x" * 2048), "synthetic.csv"),
    })
    environ = builder.get_environ()
    environ.pop("CONTENT_LENGTH", None)
    environ["wsgi.input_terminated"] = True
    try:
        assert_too_large(app.test_client().open(environ))
    finally:
        builder.close()


@pytest.mark.parametrize("value", ["0", "-1", "bad", ""])
def test_invalid_limit_fails_startup(monkeypatch, value):
    with pytest.raises(RuntimeError, match="MAX_REQUEST_BYTES"):
        make_app(monkeypatch, value)


def test_default_preserves_current_hundred_photo_sync_batch(monkeypatch):
    app = make_app(monkeypatch, None)
    assert app.config["MAX_CONTENT_LENGTH"] == 40 * 1024 * 1024
    assert app.config["MAX_CONTENT_LENGTH"] > 100 * (349528 + 16384)
