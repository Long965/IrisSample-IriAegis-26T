"""Session denominator and shared JSON/CSV projection regressions."""
import csv
import io
from datetime import datetime, timedelta
from uuid import uuid4

from test_attendance_sessions import create, payload, state
from test_session_results import correction

URL = "/api/v1/subjects/OWN/session-report"


def test_report_student_and_session_filters_share_frozen_csv_dataset(actors):
    from app import db
    from app.models import Enrollment
    client, headers = actors["client"], actors["teacher"]
    first = create(actors).json["session"]["session_id"]
    assert state(actors, first, "OPEN", 0).status_code == 200
    assert correction(actors, first).status_code == 201
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.add(Enrollment(student_id="S2", subject_id="OWN"))
    db.session.commit()
    second = create(actors).json["session"]["session_id"]
    assert state(actors, second, "OPEN", 0).status_code == 200
    for query, ids, opened in [
        ({"student_id": "S1"}, ["S1"], 2),
        ({"session_id": first}, ["S1"], 1),
        ({"student_id": "S1", "session_id": first}, ["S1"], 1),
        ({"student_id": "S1", "session_id": second}, [], 1),
        ({"student_id": "missing"}, [], 2),
        ({"session_id": first, "date_to": "2000-01-01"}, [], 0),
    ]:
        response = client.get(URL, query_string=query, headers=headers)
        assert response.status_code == 200
        data = response.json
        assert data["opened_sessions"] == opened
        assert [row["student_id"] for row in data["students"]] == ids
        assert data["total"] == len(ids)
        for key in ("student_id", "session_id"):
            if key in query:
                assert data["filters"][key] == query[key]
        export = client.get(URL + ".csv", query_string=query, headers=headers)
        assert export.status_code == 200
        rows = list(csv.DictReader(io.StringIO(export.data.decode("utf-8-sig"))))
        assert [row["student_id"] for row in rows] == ids
        for exported, row in zip(rows, data["students"]):
            assert int(exported["eligible_sessions"]) == row["eligible_sessions"] == 1
            for status, count in row["counts"].items():
                assert int(exported[status]) == count


def test_report_identity_filters_validate_without_scope_leaks(actors):
    client, headers = actors["client"], actors["teacher"]
    draft = create(actors).json["session"]["session_id"]
    foreign = create(actors, subject="OTHER", role="other").json["session"]["session_id"]
    for suffix in ("", ".csv"):
        for invalid in ("student_id=", "student_id=" + "x" * 256,
                        "student_id=S1&student_id=S2", "session_id=bad",
                        "session_id=", "session_id=" + draft + "&session_id=" + draft):
            assert client.get(URL + suffix + "?" + invalid, headers=headers).status_code == 422
        for session in (foreign, str(uuid4())):
            assert client.get(URL + suffix, query_string={"session_id": session}, headers=headers).status_code == 404
        data = client.get(URL + suffix, query_string={"session_id": draft}, headers=headers)
        assert data.status_code == 200
        if not suffix:
            assert data.json["opened_sessions"] == data.json["total"] == 0
        assert client.get(URL + suffix + "?session_id=bad", headers=actors["other"]).status_code == 403


def test_report_utc_dates_shared_csv_boundaries_and_strict_validation(actors):
    client, headers = actors["client"], actors["teacher"]
    for start in (datetime(2020, 2, 28, 23, 59, 59), datetime(2020, 2, 29),
                  datetime(2020, 2, 29, 23, 59, 59), datetime(2020, 3, 1)):
        session = create(actors, payload(start)).json["session"]["session_id"]
        assert state(actors, session, "OPEN", 0).status_code == 200
    create(actors, payload(datetime(2020, 2, 29, 12)))  # Draft excluded.
    query = "?date_from=2020-02-29&date_to=2020-02-29"
    data = client.get(URL + query, headers=headers).json
    assert data["opened_sessions"] == 2
    assert data["students"][0]["eligible_sessions"] == 2
    assert data["filters"] == {"date_from": "2020-02-29", "date_to": "2020-02-29",
                               "timezone": "UTC", "field": "starts_at"}
    rows = list(csv.DictReader(io.StringIO(client.get(URL + ".csv" + query, headers=headers).data.decode("utf-8-sig"))))
    assert len(rows) == 1
    assert int(rows[0]["UNRECORDED"]) == data["students"][0]["counts"]["UNRECORDED"] == 2
    for bound, count in [("date_from=2020-02-29", 3), ("date_to=2020-02-29", 3),
                         ("date_to=9999-12-31", 4), ("date_to=2019-12-31", 0)]:
        response = client.get(URL + "?" + bound, headers=headers)
        assert response.status_code == 200
        assert response.json["opened_sessions"] == count
    for invalid in ("date_from=2020-02-30", "date_to=20200229", "date_from=", "date_to=2020-2-29",
                    "date_from=2020-03-01&date_to=2020-02-29", "date_to=2020-02-29&date_to=2020-03-01"):
        for suffix in ("", ".csv"):
            assert client.get(URL + suffix + "?" + invalid, headers=headers).status_code == 422
    assert client.get(URL + "?page=1&page=2", headers=headers).status_code == 422
    for suffix in ("", ".csv"):
        assert client.get(URL + suffix + query, headers=actors["other"]).status_code == 403


def test_report_frozen_denominator_reopening_corrections_and_csv(actors):
    from app import db
    from app.models import Enrollment
    client, headers = actors["client"], actors["teacher"]
    assert client.get(URL, headers=headers).json["students"] == []
    first = create(actors).json["session"]["session_id"]
    second = create(actors).json["session"]["session_id"]
    create(actors, payload(datetime.utcnow() + timedelta(days=1)))
    assert state(actors, first, "OPEN", 0).status_code == 200
    assert state(actors, second, "OPEN", 0).status_code == 200
    assert correction(actors, first).status_code == 201
    assert state(actors, first, "CLOSED", 1).status_code == 200
    assert state(actors, first, "OPEN", 2).status_code == 200
    # Withdrawn students retain their historical denominator; a newly opened
    # empty roster counts as an opened session but adds no student membership.
    db.session.get(Enrollment, ("S1", "OWN")).deleted_at = datetime.utcnow()
    db.session.commit()
    empty = create(actors).json["session"]["session_id"]
    assert state(actors, empty, "OPEN", 0).status_code == 200
    data = client.get(URL, headers=headers).json
    assert (data["opened_sessions"], data["total"]) == (3, 1)
    row = data["students"][0]
    assert row["student_id"] == "S1"
    assert row["eligible_sessions"] == 2
    assert row["counts"] == {"ON_TIME": 1, "LATE": 0, "ABSENT": 0, "EXCUSED": 0, "UNRECORDED": 1}
    assert (row["present_sessions"], row["present_percent"]) == (1, 50.0)
    assert correction(actors, first, {"event_id": str(uuid4()), "status": "EXCUSED",
                                      "reason": "Reviewed", "expected_version": 1}).status_code == 201
    row = client.get(URL, headers=headers).json["students"][0]
    assert (row["eligible_sessions"], row["present_percent"], row["counts"]["EXCUSED"]) == (2, 0.0, 1)
    export = client.get(URL + ".csv", headers=headers)
    assert export.status_code == 200
    assert export.headers["Cache-Control"] == "no-store"
    rows = list(csv.DictReader(io.StringIO(export.data.decode("utf-8-sig"))))
    assert len(rows) == 1
    assert rows[0]["student_id"] == row["student_id"]
    assert int(rows[0]["eligible_sessions"]) == row["eligible_sessions"]
    assert float(rows[0]["present_percent"]) == row["present_percent"]
    for status, count in row["counts"].items():
        assert int(rows[0][status]) == count


def test_report_permissions_pagination_and_formula_identifiers(actors):
    from app import db
    from app.models import Enrollment, Student
    client, headers = actors["client"], actors["teacher"]
    for suffix in ["", ".csv"]:
        assert client.get(URL + suffix).status_code == 401
        assert client.get(URL + suffix, headers=actors["other"]).status_code == 403
    for query in ["page=0", "page=no", "page_size=101", "page_size=0", "unknown_filter=S2"]:
        assert client.get(URL + "?" + query, headers=headers).status_code == 422
    assert client.get(URL + ".csv?page=1", headers=headers).status_code == 422
    db.session.add(Student(student_id="=synthetic", full_name="Synthetic identifier"))
    db.session.flush()
    db.session.add(Enrollment(student_id="=synthetic", subject_id="OWN"))
    db.session.commit()
    session = create(actors).json["session"]["session_id"]
    assert state(actors, session, "OPEN", 0).status_code == 200
    first = client.get(URL + "?page_size=1", headers=headers).json
    second = client.get(URL + "?page=2&page_size=1", headers=headers).json
    assert first["total"] == second["total"] == 2
    assert first["students"][0]["student_id"] == "=synthetic"
    assert second["students"][0]["student_id"] == "S1"
    rows = list(csv.DictReader(io.StringIO(client.get(URL + ".csv", headers=headers).data.decode("utf-8-sig"))))
    assert rows[0]["student_id"] == "'=synthetic"
    assert len(rows) == 2
