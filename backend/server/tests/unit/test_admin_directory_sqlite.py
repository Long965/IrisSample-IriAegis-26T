"""Admin directory HTTP checks on isolated SQLite; no PostgreSQL lock proof."""
from datetime import datetime

from test_session_http_sqlite import actors  # noqa: F401


URL = "/api/v1/admins"


def test_directory_search_is_literal_scoped_and_paginated(actors):
    from app import db
    from app.models import Admin
    db.session.get(Admin, "teacher").full_name = "Literal %_ teacher"
    db.session.get(Admin, "teacher").admin_code = "GV-42"
    db.session.commit()
    client = actors["client"]
    for query in ("%_", "TEACHER@EXAMPLE.INVALID", "gv-42", "Literal"):
        data = client.get(URL, query_string={"q": query}, headers=actors["super"]).json
        assert data["total"] == 1
        assert [row["admin_id"] for row in data["items"]] == ["teacher"]
    assert client.get(URL, query_string={"q": "other"}, headers=actors["teacher"]).json["total"] == 0
    data = client.get(URL + "?role=ADMIN&limit=1&offset=1", headers=actors["super"]).json
    assert data["total"] == 2
    assert [row["admin_id"] for row in data["items"]] == ["teacher"]
    assert not {"password", "reset_token", "face_embedding"} & data["items"][0].keys()


def test_directory_excludes_deleted_and_keeps_legacy_response(actors):
    from app import db
    from app.models import Admin
    db.session.get(Admin, "other").deleted_at = datetime.utcnow()
    db.session.commit()
    data = actors["client"].get(URL + "?q=  &role=SUPER_ADMIN", headers=actors["super"]).json
    assert data["total"] == data["count"] == 1
    assert data["items"] == data["admins"]
    assert data["items"][0]["admin_id"] == "super"
    assert actors["client"].get(URL + "?q=other", headers=actors["super"]).json["total"] == 0


def test_directory_rejects_ambiguous_search_and_role(actors):
    for query in ("q=a&q=b", "q=" + "x" * 256, "q=a%00b", "q=a%0Ab",
                  "role=ADMIN&role=SUPER_ADMIN", "role=unknown", "role="):
        response = actors["client"].get(URL + "?" + query, headers=actors["super"])
        assert response.status_code == 422
    assert actors["client"].get(URL + "?q=a").status_code == 401
