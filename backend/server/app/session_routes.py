"""Scoped online session lifecycle. Legacy sync cannot write these tables."""
from datetime import datetime, timedelta
from functools import wraps
from uuid import UUID, uuid4

from flask import Blueprint, g, jsonify, request

from app import db
from app.auth import valid_admin_session
from app.models import (Admin, AuditEvent, AttendanceSession, Enrollment, SessionRoster,
                        SessionStateEvent, SessionResult, SessionResultEvent, Student, Subject)
from app.routes import error_response, require_sync_access
from app.session_policy import parse_instant, transition, validate_interval, validate_correction, checkin_window

session_bp = Blueprint("attendance_sessions", __name__)


def _audit(actor, action, target_type, target_id):
    # Same transaction as the mutation. Event targets link to immutable history
    # without copying reasons, names, recognition data or request bodies.
    db.session.add(AuditEvent(request_id=str(uuid4()), actor_type="ADMIN",
                             actor_id=actor.admin_id, action=action,
                             target_type=target_type, target_id=target_id,
                             result="SUCCESS"))


class SessionError(Exception):
    def __init__(self, code, message, status):
        self.code, self.message, self.status = code, message, status


def session_endpoint(view):
    @wraps(view)
    @require_sync_access
    def wrapped(*args, **kwargs):
        try:
            return view(*args, **kwargs)
        except SessionError as exc:
            db.session.rollback()
            return error_response(exc.code, exc.message, exc.status)
        except ValueError as exc:
            db.session.rollback()
            return error_response("VALIDATION_ERROR", str(exc), 422)
    return wrapped


def _course(subject_id):
    # Same lock ordering as sync. Refresh after waiting, including credentials.
    actor = Admin.query.filter_by(admin_id=g.current_admin.admin_id).populate_existing().with_for_update().first()
    if not valid_admin_session(g.current_admin_token_payload, actor):
        raise SessionError("INVALID_TOKEN", "Phiên đã hết hiệu lực.", 401)
    subject = Subject.query.filter_by(subject_id=subject_id).populate_existing().with_for_update().first()
    if subject is None or subject.deleted_at is not None:
        raise SessionError("NOT_FOUND", "Không tìm thấy môn học.", 404)
    if actor.role != "SUPER_ADMIN" and subject.instructor_id != actor.admin_id:
        raise SessionError("FORBIDDEN", "Chỉ GV phụ trách hoặc Super Admin được quản lý buổi.", 403)
    return subject, actor


@session_bp.get("/dashboard/session-summary")
@session_endpoint
def dashboard_session_summary():
    """Current course scope, with first-opening membership as the denominator."""
    from sqlalchemy import case, func, select, true
    from app.session_reports import STATUSES

    if request.args:
        raise ValueError("Dashboard không nhận bộ lọc từ client.")
    actor = Admin.query.filter_by(admin_id=g.current_admin.admin_id).populate_existing().with_for_update().first()
    if not valid_admin_session(g.current_admin_token_payload, actor):
        raise SessionError("INVALID_TOKEN", "Phiên đã hết hiệu lực.", 401)
    global_scope = actor.role == "SUPER_ADMIN"
    scoped = select(AttendanceSession.session_id, AttendanceSession.state,
                    AttendanceSession.opened_at).join(
                        Subject, Subject.subject_id == AttendanceSession.subject_id).where(
                            Subject.deleted_at.is_(None))
    if not global_scope:
        scoped = scoped.where(Subject.instructor_id == actor.admin_id)
    scoped = scoped.cte("scoped_sessions")
    # Both aggregates share one SQL statement/snapshot. Reopening adds no rows.
    lifecycle = select(func.count().label("total_sessions"),
                       func.count(scoped.c.opened_at).label("opened_sessions"),
                       *[func.coalesce(func.sum(case((scoped.c.state == value, 1), else_=0)), 0)
                         .label(value) for value in ("DRAFT", "OPEN", "CLOSED")]).select_from(scoped).subquery()
    status = func.coalesce(SessionResult.status, "UNRECORDED")
    results = select(func.count().label("eligible_entries"),
                     *[func.coalesce(func.sum(case((status == value, 1), else_=0)), 0)
                       .label(value) for value in STATUSES]).select_from(SessionRoster).join(
                           scoped, scoped.c.session_id == SessionRoster.session_id).outerjoin(
                               SessionResult, (SessionResult.session_id == SessionRoster.session_id)
                               & (SessionResult.student_id == SessionRoster.student_id)).where(
                                   scoped.c.opened_at.isnot(None)).subquery()
    row = db.session.execute(select(*lifecycle.c, *results.c).select_from(
        lifecycle.join(results, true()))).mappings().one()
    counts = {value: int(row[value]) for value in STATUSES}
    eligible = int(row["eligible_entries"])
    present = counts["ON_TIME"] + counts["LATE"]
    response = jsonify({"scope": "GLOBAL" if global_scope else "OWNED",
                        "actor_id": actor.admin_id,
                        "total_sessions": int(row["total_sessions"]),
                        "opened_sessions": int(row["opened_sessions"]),
                        "states": {value: int(row[value]) for value in ("DRAFT", "OPEN", "CLOSED")},
                        "denominator": "FIRST_OPEN_ROSTER_ALL_STATUSES",
                        "eligible_entries": eligible, "counts": counts,
                        "present_entries": present,
                        "present_percent": round(100 * present / eligible, 2) if eligible else None})
    response.headers["Cache-Control"] = "no-store"
    return response


def _body(fields):
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        raise SessionError("INVALID_JSON", "Body phải là JSON object.", 400)
    if set(data) != set(fields):
        raise ValueError("Thiếu trường bắt buộc hoặc có trường không được phép.")
    return data


def _session(subject_id, session_id):
    row = AttendanceSession.query.filter_by(session_id=session_id, subject_id=subject_id).populate_existing().with_for_update().first()
    if row is None:
        raise SessionError("NOT_FOUND", "Không tìm thấy buổi học.", 404)
    return row


def _semester_date(value):
    if not value:
        return None
    for pattern in ("%Y-%m-%d", "%d/%m/%Y"):
        try:
            return datetime.strptime(value, pattern).date()
        except (ValueError, TypeError):
            pass
    raise ValueError("Ngày học kỳ không hợp lệ; cập nhật môn trước khi mở buổi.")


@session_bp.post("/subjects/<subject_id>/sessions")
@session_endpoint
def create_session(subject_id):
    data = _body({"session_id", "title", "starts_at", "ends_at"})
    try:
        session_id = str(UUID(data["session_id"]))
    except (ValueError, TypeError, AttributeError):
        raise ValueError("Mã buổi phải là UUID.") from None
    title = data["title"]
    if not isinstance(title, str) or not 1 <= len(title.strip()) <= 200 or any(ord(c) < 32 for c in title):
        raise ValueError("Tên buổi phải có 1–200 ký tự.")
    start, end = parse_instant(data["starts_at"]), parse_instant(data["ends_at"])
    validate_interval(start, end)
    _, actor = _course(subject_id)
    # Course row serializes creation/retry for this course; UUID is globally unique.
    # Global UUID advisory lock also handles a malicious cross-course reuse safely.
    import sqlalchemy as sa
    db.session.execute(sa.text("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))"),
                       {"key": "session:" + session_id})
    existing = db.session.get(AttendanceSession, session_id)
    if existing is not None:
        if (existing.subject_id != subject_id or existing.title != title.strip()
                or existing.starts_at != start or existing.ends_at != end):
            raise SessionError("SESSION_CONFLICT", "Mã buổi đã dùng cho nội dung khác.", 409)
        return jsonify({"session": existing.to_dict()}), 200
    row = AttendanceSession(session_id=session_id, subject_id=subject_id, title=title.strip(),
                            starts_at=start, ends_at=end, created_by=actor.admin_id)
    db.session.add(row)
    _audit(actor, "SESSION_CREATE", "SESSION", session_id)
    db.session.commit()
    return jsonify({"session": row.to_dict()}), 201


@session_bp.get("/subjects/<subject_id>/sessions")
@session_endpoint
def list_sessions(subject_id):
    _course(subject_id)
    try:
        page = int(request.args.get("page", "1"))
        size = int(request.args.get("page_size", "20"))
    except ValueError:
        raise ValueError("Phân trang không hợp lệ.") from None
    if page < 1 or not 1 <= size <= 100:
        raise ValueError("Phân trang không hợp lệ.")
    query = AttendanceSession.query.filter_by(subject_id=subject_id)
    count = query.count()
    rows = query.order_by(AttendanceSession.starts_at.desc(), AttendanceSession.session_id).offset((page - 1) * size).limit(size).all()
    return jsonify({"sessions": [row.to_dict() for row in rows], "total": count, "page": page, "page_size": size})


@session_bp.post("/subjects/<subject_id>/sessions/<session_id>/state")
@session_endpoint
def set_session_state(subject_id, session_id):
    data = _body({"state", "expected_version"})
    if not isinstance(data["state"], str) or type(data["expected_version"]) is not int or data["expected_version"] < 0:
        raise ValueError("Trạng thái hoặc phiên bản không hợp lệ.")
    subject, actor = _course(subject_id)
    row = _session(subject_id, session_id)
    try:
        changed = transition(row.state, data["state"], row.version, data["expected_version"])
    except RuntimeError as exc:
        raise SessionError("SESSION_CONFLICT", str(exc), 409) from None
    if not changed:
        return jsonify({"session": row.to_dict()})
    now = datetime.utcnow()
    if row.opened_at is None:
        if now < row.starts_at:
            raise SessionError("SESSION_IN_FUTURE", "Chưa đến giờ mở buổi.", 409)
        local_date = (row.starts_at + timedelta(hours=7)).date()
        semester_start = _semester_date(subject.semester_start_date)
        semester_end = _semester_date(subject.semester_end_date)
        if (semester_start and local_date < semester_start) or (semester_end and local_date > semester_end):
            raise SessionError("OUTSIDE_SEMESTER", "Buổi nằm ngoài học kỳ của môn.", 409)
        # Course lock serializes with existing enrollment sync/withdrawal writes.
        # Hold students before enrollment locks, matching authorization.py ordering.
        students = Student.query.join(Enrollment, Enrollment.student_id == Student.student_id).filter(
            Enrollment.subject_id == subject_id, Enrollment.deleted_at.is_(None),
            Student.deleted_at.is_(None)).order_by(Student.student_id).populate_existing().with_for_update(of=Student).all()
        Enrollment.query.filter_by(subject_id=subject_id).order_by(Enrollment.student_id).populate_existing().with_for_update().all()
        db.session.add_all([SessionRoster(session_id=row.session_id, student_id=student.student_id,
                                        student_name=student.full_name) for student in students])
        row.opened_at = now  # also freezes an empty roster; never use roster count as marker
    previous = row.state
    row.state = data["state"]
    row.version += 1
    row.closed_at = now if row.state == "CLOSED" else None
    event_id = str(uuid4())
    db.session.add(SessionStateEvent(event_id=event_id, session_id=row.session_id, actor_id=actor.admin_id,
                                    from_state=previous, to_state=row.state, version=row.version))
    action = "SESSION_REOPEN" if previous == "CLOSED" else "SESSION_" + row.state
    _audit(actor, action, "SESSION_STATE_EVENT", event_id)
    db.session.commit()
    return jsonify({"session": row.to_dict()})


@session_bp.get("/subjects/<subject_id>/sessions/<session_id>/roster")
@session_endpoint
def session_roster(subject_id, session_id):
    _course(subject_id)
    row = _session(subject_id, session_id)
    # Explicit projection; the name is the saved snapshot, not the current profile.
    rows = SessionRoster.query.filter_by(session_id=session_id).order_by(SessionRoster.student_id).all()
    return jsonify({"session": row.to_dict(), "roster": [
        {"student_id": item.student_id, "full_name": item.student_name} for item in rows]})


@session_bp.post("/subjects/<subject_id>/sessions/<session_id>/results/<student_id>/corrections")
@session_endpoint
def correct_result(subject_id, session_id, student_id):
    data = _body({"event_id", "status", "reason", "expected_version"})
    reason = validate_correction(data)
    try:
        event_id = str(UUID(data["event_id"]))
    except (ValueError, TypeError, AttributeError):
        raise ValueError("Correction event must be a UUID.") from None
    _, actor = _course(subject_id)
    session = _session(subject_id, session_id)
    if session.opened_at is None:
        raise SessionError("SESSION_NOT_OPENED", "Open the session before correcting attendance.", 409)
    if db.session.get(SessionRoster, (session_id, student_id)) is None:
        raise SessionError("NOT_IN_ROSTER", "Student is not in the original session roster.", 409)
    # Event UUID is global; lock retries across courses as for session creation.
    import sqlalchemy as sa
    db.session.execute(sa.text("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))"),
                       {"key": "correction:" + event_id})
    existing = db.session.get(SessionResultEvent, event_id)
    if existing is not None:
        if (existing.session_id != session_id or existing.student_id != student_id
                or existing.actor_id != actor.admin_id or existing.after_method != "MANUAL"
                or existing.after_status != data["status"]
                or existing.reason != reason or existing.version != data["expected_version"] + 1):
            raise SessionError("CORRECTION_CONFLICT", "Correction ID already used for other content.", 409)
        return jsonify({"event": existing.to_dict(), "result": db.session.get(SessionResult, (session_id, student_id)).to_dict()}), 200
    row = db.session.get(SessionResult, (session_id, student_id))
    current_version = row.version if row else 0
    if current_version != data["expected_version"]:
        raise SessionError("RESULT_CONFLICT", "Attendance changed; reload before retrying.", 409)
    previous_status, previous_method = (row.status, row.method) if row else (None, None)
    if row is None:
        row = SessionResult(session_id=session_id, student_id=student_id)
        db.session.add(row)
    row.status, row.method = data["status"], "MANUAL"
    row.version, row.updated_at = current_version + 1, datetime.utcnow()
    # Flush parent first: audit FK must never point to an absent result.
    db.session.flush()
    event = SessionResultEvent(event_id=event_id, session_id=session_id, student_id=student_id,
                               actor_id=actor.admin_id, reason=reason, before_status=previous_status,
                               before_method=previous_method, after_status=row.status,
                               after_method=row.method, version=row.version)
    db.session.add(event)
    _audit(actor, "SESSION_RESULT_CORRECT", "SESSION_RESULT_EVENT", event_id)
    db.session.commit()
    return jsonify({"event": event.to_dict(), "result": row.to_dict()}), 201


@session_bp.post("/subjects/<subject_id>/sessions/<session_id>/results/<student_id>/face")
@session_endpoint
def record_face(subject_id, session_id, student_id):
    """Approved trust boundary: teacher app verifies FACE locally, not this server."""
    data = _body({"event_id", "expected_session_version"})
    try:
        event_id = str(UUID(data["event_id"]))
    except (ValueError, TypeError, AttributeError):
        raise ValueError("Face event must be a UUID.") from None
    if type(data["expected_session_version"]) is not int or data["expected_session_version"] < 0:
        raise ValueError("Invalid session version.")
    _, actor = _course(subject_id)
    session = _session(subject_id, session_id)
    if db.session.get(SessionRoster, (session_id, student_id)) is None:
        raise SessionError("NOT_IN_ROSTER", "Student is not in the original session roster.", 409)
    import sqlalchemy as sa
    # Share the global event namespace with corrections; prevent cross-route UUID reuse.
    db.session.execute(sa.text("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))"),
                       {"key": "correction:" + event_id})
    existing = db.session.get(SessionResultEvent, event_id)
    if existing is not None:
        if (existing.session_id != session_id or existing.student_id != student_id
                or existing.actor_id != actor.admin_id or existing.after_method != "FACE"):
            raise SessionError("RESULT_CONFLICT", "Event ID already used for other content.", 409)
        return jsonify({"event": existing.to_dict(), "result": db.session.get(SessionResult, (session_id, student_id)).to_dict()}), 200
    if session.state != "OPEN" or session.version != data["expected_session_version"]:
        raise SessionError("SESSION_CONFLICT", "Session changed or is closed; reload.", 409)
    if db.session.get(SessionResult, (session_id, student_id)) is not None:
        raise SessionError("RESULT_CONFLICT", "Already recorded; use a reasoned correction.", 409)
    now = datetime.utcnow()
    status = checkin_window(now, session.starts_at, session.ends_at)
    if status not in ("ON_TIME", "LATE"):
        raise SessionError("OUTSIDE_CHECKIN_WINDOW", "Outside automatic attendance window.", 409)
    row = SessionResult(session_id=session_id, student_id=student_id, status=status,
                        method="FACE", version=1, updated_at=now)
    db.session.add(row)
    db.session.flush()
    event = SessionResultEvent(event_id=event_id, session_id=session_id, student_id=student_id,
                               actor_id=actor.admin_id, reason="Local FACE success asserted by trusted teacher application",
                               before_status=None, before_method=None, after_status=status,
                               after_method="FACE", version=1)
    db.session.add(event)
    _audit(actor, "SESSION_FACE_ASSERT", "SESSION_RESULT_EVENT", event_id)
    db.session.commit()
    return jsonify({"event": event.to_dict(), "result": row.to_dict()}), 201


@session_bp.get("/subjects/<subject_id>/sessions/<session_id>/results")
@session_endpoint
def session_results(subject_id, session_id):
    _course(subject_id)
    session = _session(subject_id, session_id)
    rows = db.session.query(SessionRoster, SessionResult).outerjoin(
        SessionResult, (SessionResult.session_id == SessionRoster.session_id)
        & (SessionResult.student_id == SessionRoster.student_id)).filter(
            SessionRoster.session_id == session_id).order_by(SessionRoster.student_id).all()
    counts = {status: 0 for status in ("ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED")}
    results = []
    for roster, result in rows:
        status = result.status if result else "UNRECORDED"
        counts[status] += 1
        results.append({"student_id": roster.student_id, "full_name": roster.student_name,
                        "status": status, "result": result.to_dict() if result else None})
    return jsonify({"session": session.to_dict(), "results": results,
                    "summary": {"roster_count": len(rows), "counts": counts}})


@session_bp.get("/subjects/<subject_id>/sessions/<session_id>/results/<student_id>/history")
@session_endpoint
def result_history(subject_id, session_id, student_id):
    _course(subject_id)
    _session(subject_id, session_id)
    if db.session.get(SessionRoster, (session_id, student_id)) is None:
        raise SessionError("NOT_FOUND", "Student is not in this roster.", 404)
    rows = SessionResultEvent.query.filter_by(session_id=session_id, student_id=student_id).order_by(SessionResultEvent.version).all()
    return jsonify({"history": [event.to_dict() for event in rows]})


@session_bp.get("/subjects/<subject_id>/session-report")
@session_endpoint
def session_report(subject_id):
    from app.session_reports import report_query, report_row, opened_count, parse_report_dates
    _course(subject_id)
    dates = parse_report_dates(request.args, pagination=True)
    if "session_id" in dates:
        _session(subject_id, dates["session_id"])
    try:
        page, size = int(request.args.get("page", "1")), int(request.args.get("page_size", "20"))
    except ValueError:
        raise ValueError("Invalid report pagination.") from None
    if page < 1 or not 1 <= size <= 100:
        raise ValueError("Invalid report pagination.")
    query = report_query(subject_id, dates)
    total = query.count()
    rows = query.order_by(SessionRoster.student_id).offset((page - 1) * size).limit(size).all()
    return jsonify({"subject_id": subject_id, "opened_sessions": opened_count(subject_id, dates),
                    "filters": {"date_from": request.args.get("date_from"),
                                "date_to": request.args.get("date_to"), "timezone": "UTC", "field": "starts_at",
                                **{key: dates[key] for key in ("student_id", "session_id") if key in dates}},
                    "total": total, "page": page, "page_size": size,
                    "denominator": "FIRST_OPEN_ROSTER_ALL_STATUSES",
                    "students": [report_row(row) for row in rows]})


def _teacher_report(teacher_id, export=False):
    from app.session_reports import (STATUSES, csv_cell, parse_report_dates, report_row,
                                     teacher_opened_count, teacher_report_query)
    actor = Admin.query.filter_by(admin_id=g.current_admin.admin_id).populate_existing().with_for_update().first()
    if not valid_admin_session(g.current_admin_token_payload, actor):
        raise SessionError("INVALID_TOKEN", "Session is no longer valid.", 401)
    if actor.role != "SUPER_ADMIN":
        raise SessionError("FORBIDDEN", "Super Admin required for teacher reports.", 403)
    teacher = db.session.get(Admin, teacher_id)
    if teacher is None or teacher.role not in {"ADMIN", "SUPER_ADMIN"}:
        raise SessionError("NOT_FOUND", "Teacher not found.", 404)
    dates = parse_report_dates(request.args, pagination=not export)
    if "session_id" in dates:
        scoped = AttendanceSession.query.join(Subject, Subject.subject_id == AttendanceSession.subject_id).filter(
            AttendanceSession.session_id == dates["session_id"], Subject.deleted_at.is_(None),
            Subject.instructor_id == teacher_id).first()
        if scoped is None:
            raise SessionError("NOT_FOUND", "Session is not in this teacher's current courses.", 404)
    query = teacher_report_query(teacher_id, dates)
    if export:
        import csv
        import io
        from flask import Response
        output = io.StringIO(newline="")
        writer = csv.writer(output)
        writer.writerow(["student_id", "eligible_sessions", *STATUSES, "present_sessions", "present_percent"])
        for row in query.order_by(SessionRoster.student_id).all():
            value = report_row(row)
            writer.writerow([csv_cell(value["student_id"]), value["eligible_sessions"],
                             *[value["counts"][status] for status in STATUSES],
                             value["present_sessions"], value["present_percent"]])
        response = Response("\ufeff" + output.getvalue(), content_type="text/csv; charset=utf-8", headers={
            "Content-Disposition": 'attachment; filename="teacher-session-report.csv"', "Cache-Control": "no-store"})
        _audit(actor, "TEACHER_REPORT_CSV_PREPARE", "ADMIN", teacher_id)
        db.session.commit()
        return response
    try:
        page, size = int(request.args.get("page", "1")), int(request.args.get("page_size", "20"))
    except ValueError:
        raise ValueError("Invalid report pagination.") from None
    if page < 1 or not 1 <= size <= 100:
        raise ValueError("Invalid report pagination.")
    total = query.count()
    rows = query.order_by(SessionRoster.student_id).offset((page - 1) * size).limit(size).all()
    response = jsonify({"teacher_id": teacher_id, "assignment_scope": "CURRENT_COURSE_ASSIGNMENT",
                        "opened_sessions": teacher_opened_count(teacher_id, dates),
                        "filters": {"date_from": request.args.get("date_from"),
                                    "date_to": request.args.get("date_to"), "timezone": "UTC", "field": "starts_at",
                                    **{key: dates[key] for key in ("student_id", "session_id") if key in dates}},
                        "total": total, "page": page, "page_size": size,
                        "denominator": "FIRST_OPEN_ROSTER_ALL_STATUSES",
                        "students": [report_row(row) for row in rows]})
    response.headers["Cache-Control"] = "no-store"
    return response


@session_bp.get("/teachers/<teacher_id>/session-report")
@session_endpoint
def teacher_session_report(teacher_id):
    return _teacher_report(teacher_id)


@session_bp.get("/teachers/<teacher_id>/session-report.csv")
@session_endpoint
def teacher_session_report_csv(teacher_id):
    return _teacher_report(teacher_id, export=True)


@session_bp.get("/subjects/<subject_id>/session-report.csv")
@session_endpoint
def session_report_csv(subject_id):
    import csv
    import io
    from flask import Response
    from app.session_reports import STATUSES, csv_cell, report_query, report_row, parse_report_dates
    _, actor = _course(subject_id)
    dates = parse_report_dates(request.args)
    if "session_id" in dates:
        _session(subject_id, dates["session_id"])
    output = io.StringIO(newline="")
    writer = csv.writer(output)
    writer.writerow(["student_id", "eligible_sessions", *STATUSES, "present_sessions", "present_percent"])
    for row in report_query(subject_id, dates).order_by(SessionRoster.student_id).all():
        value = report_row(row)
        writer.writerow([csv_cell(value["student_id"]), value["eligible_sessions"],
                         *[value["counts"][status] for status in STATUSES],
                         value["present_sessions"], value["present_percent"]])
    response = Response("\ufeff" + output.getvalue(), content_type="text/csv; charset=utf-8", headers={
        "Content-Disposition": 'attachment; filename="session-report.csv"', "Cache-Control": "no-store"})
    # This records server preparation, not successful delivery/storage by a device.
    # Filters and CSV contents are intentionally excluded from audit metadata.
    _audit(actor, "SESSION_REPORT_CSV_PREPARE", "SUBJECT", subject_id)
    db.session.commit()
    return response
