import os
from pathlib import Path
import yaml
from flask import Flask, Response, jsonify, request
from flask_sqlalchemy import SQLAlchemy
from flask_migrate import Migrate
from werkzeug.exceptions import HTTPException, RequestEntityTooLarge

db = SQLAlchemy()
migrate = Migrate()


def _load_openapi_text() -> str:
    candidates = [
        Path("/docs/openapi.yml"),
        Path(__file__).resolve().parent.parent.parent / "docs" / "openapi.yml",
        Path(__file__).resolve().parent / "openapi.yml",
    ]
    for path in candidates:
        if path.is_file():
            spec = yaml.safe_load(path.read_text(encoding="utf-8"))
            qr = yaml.safe_load((Path(__file__).resolve().parent / "qr_openapi.yml").read_text(encoding="utf-8"))
            collaboration = yaml.safe_load((Path(__file__).resolve().parent / "collaboration_openapi.yml").read_text(encoding="utf-8"))
            spec.setdefault("paths", {}).update(qr["paths"])
            spec["paths"].update(collaboration["paths"])
            for kind in ("schemas", "responses", "securitySchemes"):
                target = spec.setdefault("components", {}).setdefault(kind, {})
                for name, value in qr.get("components", {}).get(kind, {}).items():
                    if name not in target:
                        target[name] = value
                for name, value in collaboration.get("components", {}).get(kind, {}).items():
                    if name not in target:
                        target[name] = value
            return yaml.safe_dump(spec, sort_keys=False, allow_unicode=True)
    raise FileNotFoundError("Không tìm thấy tệp đặc tả openapi.yml.")


SWAGGER_UI_HTML = """<!DOCTYPE html>
<html lang="vi">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Project_HKDN API Documentation (Swagger UI)</title>
  <link rel="stylesheet" href="https://unpkg.com/swagger-ui-dist@5.11.0/swagger-ui.css" />
  <style>
    body { margin: 0; background: #fafafa; }
  </style>
</head>
<body>
  <div id="swagger-ui"></div>
  <script src="https://unpkg.com/swagger-ui-dist@5.11.0/swagger-ui-bundle.js"></script>
  <script>
    window.onload = function() {
      window.ui = SwaggerUIBundle({
        url: "/openapi.json",
        dom_id: "#swagger-ui",
        deepLinking: true,
        persistAuthorization: true
      });
    };
  </script>
</body>
</html>
"""


def create_app():
    app = Flask(__name__)

    database_url = os.environ["DATABASE_URL"]
    secret_key = os.environ["SECRET_KEY"]
    if not database_url or not secret_key:
        raise RuntimeError("DATABASE_URL and SECRET_KEY must be set")

    if database_url.startswith("postgresql://"):
        database_url = database_url.replace("postgresql://", "postgresql+psycopg2://", 1)

    app.config["SQLALCHEMY_DATABASE_URI"] = database_url
    app.config["SQLALCHEMY_TRACK_MODIFICATIONS"] = False
    app.config["SECRET_KEY"] = secret_key

    # 100 sync records can each contain a base64-encoded 256 KiB photo.
    try:
        request_limit = int(os.environ.get("MAX_REQUEST_BYTES", 40 * 1024 * 1024))
        if request_limit <= 0:
            raise ValueError
    except ValueError as exc:
        raise RuntimeError("MAX_REQUEST_BYTES must be a positive integer") from exc
    app.config["MAX_CONTENT_LENGTH"] = request_limit

    @app.before_request
    def reject_oversized_request():
        # Reject declared oversize bodies before authentication/DB/queue work.
        # MAX_CONTENT_LENGTH also bounds reads performed by Werkzeug parsers.
        if request.content_length is not None and request.content_length > request_limit:
            raise RequestEntityTooLarge()

    @app.errorhandler(413)
    def handle_413(err):
        return jsonify({"error": {
            "code": "PAYLOAD_TOO_LARGE",
            "message": "Request body exceeds the configured size limit.",
        }}), 413

    db.init_app(app)

    migrate.init_app(app, db)   

    # Import models để Flask-Migrate / Alembic nhận diện đầy đủ 6 bảng
    from app import models  # noqa: F401
    from app import qr_models  # noqa: F401
    from app import collaboration_models  # noqa: F401
    from app.routes import api_bp

    # Đăng ký blueprint ở cả /api/v1 (chuẩn có version) và gốc / (tương thích ngược)
    app.register_blueprint(api_bp, url_prefix="/api/v1")
    app.register_blueprint(api_bp, name="api_root", url_prefix="")
    from app.student_routes import student_bp
    app.register_blueprint(student_bp, url_prefix="/api/v1")
    app.register_blueprint(student_bp, name="student_self_root", url_prefix="")
    from app.session_routes import session_bp
    app.register_blueprint(session_bp, url_prefix="/api/v1")
    app.register_blueprint(session_bp, name="attendance_sessions_root", url_prefix="")
    from app.admin_routes import admin_bp
    app.register_blueprint(admin_bp, url_prefix="/api/v1")
    app.register_blueprint(admin_bp, name="admin_lifecycle_root", url_prefix="")
    from app.qr_routes import qr_bp
    app.register_blueprint(qr_bp, url_prefix="/api/v1")
    from app.collaboration_routes import collaboration_bp
    app.register_blueprint(collaboration_bp, url_prefix="/api/v1")

    @app.route("/openapi.yml", methods=["GET"])
    @app.route("/api/v1/openapi.yml", methods=["GET"])
    def serve_openapi_yaml():
        return Response(_load_openapi_text(), mimetype="application/yaml")

    @app.route("/openapi.json", methods=["GET"])
    @app.route("/api/v1/openapi.json", methods=["GET"])
    def serve_openapi_json():
        spec = yaml.safe_load(_load_openapi_text())
        return jsonify(spec), 200

    @app.route("/apidocs", methods=["GET"])
    @app.route("/apidocs/", methods=["GET"])
    @app.route("/swagger", methods=["GET"])
    @app.route("/docs", methods=["GET"])
    def serve_swagger_ui():
        return Response(SWAGGER_UI_HTML, mimetype="text/html")

    # Xử lý lỗi chuẩn JSON {"error": {"code": ..., "message": ...}}
    @app.errorhandler(400)
    def handle_400(err):
        return (
            jsonify(
                {
                    "error": {
                        "code": "BAD_REQUEST",
                        "message": getattr(err, "description", "Yêu cầu không hợp lệ."),
                    }
                }
            ),
            400,
        )

    @app.errorhandler(401)
    def handle_401(err):
        return (
            jsonify(
                {
                    "error": {
                        "code": "UNAUTHORIZED",
                        "message": getattr(err, "description", "Chưa xác thực hoặc token không hợp lệ."),
                    }
                }
            ),
            401,
        )

    @app.errorhandler(404)
    def handle_404(err):
        return (
            jsonify(
                {
                    "error": {
                        "code": "NOT_FOUND",
                        "message": getattr(err, "description", "Đường dẫn hoặc tài nguyên không tồn tại."),
                    }
                }
            ),
            404,
        )

    @app.errorhandler(405)
    def handle_405(err):
        return (
            jsonify(
                {
                    "error": {
                        "code": "METHOD_NOT_ALLOWED",
                        "message": getattr(err, "description", "Phương thức HTTP không được phép."),
                    }
                }
            ),
            405,
        )

    @app.errorhandler(500)
    def handle_500(err):
        return (
            jsonify(
                {
                    "error": {
                        "code": "INTERNAL_SERVER_ERROR",
                        "message": "Lỗi hệ thống nội bộ trên Server.",
                    }
                }
            ),
            500,
        )

    @app.cli.command("seed-admin")
    def seed_admin_command():
        """Seed samples only on the dedicated isolated test database."""
        from seed_admin import seed_default_admins

        seed_default_admins()
        print("Đã khởi tạo tài khoản Admin mẫu thành công.")

    @app.cli.command("verify-phase2")
    def verify_phase2_command():
        """Kiểm tra toàn bộ hạ tầng Giai đoạn 2: PostgreSQL, pgvector(192), 6 bảng & Trigger seq."""
        import sqlalchemy as sa

        ext = db.session.execute(
            sa.text("SELECT extversion FROM pg_extension WHERE extname = 'vector'")
        ).scalar()
        print(f"[1] Extension pgvector: {'OK (v' + str(ext) + ')' if ext else 'MISSING'}")

        seq_exists = db.session.execute(
            sa.text("SELECT to_regclass('public.global_sync_seq')")
        ).scalar()
        print(f"[2] Sequence global_sync_seq: {'OK' if seq_exists else 'MISSING'}")

        tables = [
            "admin",
            "subjects",
            "students",
            "enrollments",
            "checkin_history",
            "email_recipients",
        ]
        for t in tables:
            reg = db.session.execute(
                sa.text("SELECT to_regclass(:tbl)"), {"tbl": f"public.{t}"}
            ).scalar()
            print(f"    - Bảng {t:<18}: {'OK' if reg else 'MISSING'}")

        vec_type = db.session.execute(
            sa.text(
                "SELECT format_type(a.atttypid, a.atttypmod) FROM pg_attribute a "
                "WHERE a.attrelid = 'students'::regclass AND a.attname = 'face_embedding'"
            )
        ).scalar()
        print(f"[3] Kiểu dữ liệu face_embedding: {vec_type}")

    return app

