"""Cross-device operations. Teacher imports assert LOCAL Face, never server Iris."""
from datetime import datetime, timedelta
from functools import wraps
from io import BytesIO
import hashlib
import json
from uuid import uuid4
import sqlalchemy as sa
from flask import Blueprint, g, jsonify, request, Response
from PIL import Image, UnidentifiedImageError
from app import db
from app.auth import valid_student_session
from app.models import (Student, StudentAccount, Subject, Enrollment, SessionRoster,
                        SessionResult, SessionResultEvent, AuditEvent)
from app.collaboration_models import (CollaborationReceipt, RemoteException,
                                      RemoteExceptionDecision, LocalAttendanceImport)
from app.session_routes import SessionError, _course, _session, _body, _audit, session_endpoint
from app.session_policy import parse_instant, checkin_window
from app.student_routes import require_student
from app.qr_routes import _uuid, _response, _lock_event
from app.routes import error_response, require_sync_access

collaboration_bp = Blueprint("collaboration", __name__)
PROFILE_FIELDS = {"full_name", "email", "phone"}

@collaboration_bp.get("/sync/revision-capabilities")
@require_sync_access
def revision_capabilities():
    inspector = sa.inspect(db.engine)
    ready = all(inspector.has_table(name) for name in ("collaboration_receipts", "remote_attendance_exceptions", "remote_exception_decisions", "local_attendance_imports"))
    return _response({"contract": "IRIAEGIS_SYNC_REVISION_V1", "enabled": ready, "tables": ["students"]})


def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, separators=(",", ":"),
                                     ensure_ascii=True).encode()).hexdigest()


def number(value):
    if type(value) is not int or not 0 <= value <= 9223372036854775807:
        raise ValueError("Invalid version.")
    return value


def note(value):
    if (not isinstance(value, str) or not 10 <= len(value.strip()) <= 1000
            or any(ord(c) < 32 and c not in "\n\t" for c in value)):
        raise ValueError("Provide a reason of 10-1000 characters.")
    return value.strip()


def _student(subject, student):
    row = Student.query.filter_by(student_id=student, deleted_at=None).populate_existing().with_for_update().first()
    membership = Enrollment.query.filter_by(subject_id=subject, student_id=student, deleted_at=None).populate_existing().with_for_update().first()
    if row is None or membership is None:
        raise SessionError("NOT_ENROLLED", "Student is no longer enrolled.", 409)
    return row


def _roster(session, student):
    if db.session.get(SessionRoster, (session, student)) is None:
        raise SessionError("NOT_IN_ROSTER", "Student is not in the first-open roster.", 409)


def _open(session, expected):
    if session.state != "OPEN" or session.version != number(expected):
        raise SessionError("SESSION_CONFLICT", "Reload the open session.", 409)


def _receipt(event, actor, operation, target, data):
    _lock_event(event)
    row = db.session.get(CollaborationReceipt, event)
    if row:
        if (row.actor_id != actor.admin_id or row.operation != operation
                or row.target_id != target or row.body_sha256 != digest(data)):
            raise SessionError("EVENT_CONFLICT", "Operation ID reused with different content.", 409)
        return row.response


def _save_receipt(event, actor, operation, target, data, response):
    db.session.add(CollaborationReceipt(event_id=event, actor_id=actor.admin_id,
                    operation=operation, target_id=target, body_sha256=digest(data), response=response))


def revision(row):
    return {"student_id": row.student_id, "uuid": row.uuid, "seq": int(row.seq),
            "fields": {field: getattr(row, field) for field in sorted(PROFILE_FIELDS)}}


@collaboration_bp.get("/subjects/<subject_id>/students/<student_id>/revision")
@session_endpoint
def student_revision(subject_id, student_id):
    _course(subject_id)
    return _response(revision(_student(subject_id, student_id)))


@collaboration_bp.put("/subjects/<subject_id>/students/<student_id>/revision")
@session_endpoint
def merge_student(subject_id, student_id):
    data = _body({"event_id", "expected_seq", "fields"})
    event = _uuid(data["event_id"])
    _, actor = _course(subject_id)
    row = _student(subject_id, student_id)
    fields = data["fields"]
    if not isinstance(fields, dict) or not fields or set(fields) - PROFILE_FIELDS:
        raise ValueError("Only editable profile fields may be merged.")
    if any(value is not None and (not isinstance(value, str) or len(value) > 255
           or any(ord(c) < 32 for c in value)) for value in fields.values()):
        raise ValueError("Invalid profile field.")
    if "full_name" in fields and (not fields["full_name"] or not fields["full_name"].strip()):
        raise ValueError("Name is required.")
    if fields.get("phone") is not None and len(fields["phone"]) > 50:
        raise ValueError("Phone is too long.")
    from app.csv_validation import valid_contact
    if not valid_contact({"email": fields.get("email", row.email) or "",
                          "phone": fields.get("phone", row.phone) or ""}):
        raise ValueError("Invalid contact.")
    prior = _receipt(event, actor, "STUDENT_MERGE", student_id, data)
    if prior:
        return _response(prior)
    if int(row.seq) != number(data["expected_seq"]):
        return _response({"error": {"code": "VERSION_CONFLICT", "message": "Student changed; review again."},
                          "current": revision(row)}, 409)
    for field, value in fields.items():
        setattr(row, field, value)
    row.updated_at = datetime.utcnow()
    # Same global sequence as all other writes. PostgreSQL's existing metadata
    # trigger may allocate another value; refresh always returns authoritative seq.
    row.seq = db.session.execute(sa.select(sa.func.nextval("global_sync_seq"))).scalar_one()
    db.session.flush()
    db.session.refresh(row)
    response = revision(row)
    _save_receipt(event, actor, "STUDENT_MERGE", student_id, data, response)
    _audit(actor, "STUDENT_CONFLICT_RESOLVE", "STUDENT", student_id)
    db.session.commit()
    return _response(response)


@collaboration_bp.post("/subjects/<subject_id>/sessions/<session_id>/local-imports")
@session_endpoint
def import_local(subject_id, session_id):
    data = _body({"event_id", "expected_session_version", "records"})
    event = _uuid(data["event_id"])
    _, actor = _course(subject_id)
    session = _session(subject_id, session_id)
    records = data["records"]
    if not isinstance(records, list) or not 1 <= len(records) <= 50:
        raise ValueError("Import 1-50 bound attendance records.")
    prior = _receipt(event, actor, "LOCAL_IMPORT", session_id, data)
    if prior:
        return _response(prior)
    _open(session, data["expected_session_version"])
    prepared, students, sources = [], set(), set()
    for record in records:
        if not isinstance(record, dict) or set(record) != {"source_event_id", "student_id", "source_actor", "source_kind", "captured_at"}:
            raise ValueError("Invalid Local import record.")
        _uuid(record["source_event_id"])
    for record in sorted(records, key=lambda r: r["source_event_id"]):
        if not isinstance(record, dict) or set(record) != {"source_event_id", "student_id", "source_actor", "source_kind", "captured_at"}:
            raise ValueError("Invalid Local import record.")
        source = _uuid(record["source_event_id"])
        if record["source_event_id"] != source:
            raise ValueError("Source identifier must use canonical lowercase UUID.")
        student = record["student_id"]
        if not isinstance(student, str) or not 1 <= len(student) <= 255:
            raise ValueError("Invalid student.")
        if student in students or source in sources:
            raise ValueError("Duplicate source or student in batch.")
        students.add(student); sources.add(source)
        if record["source_actor"] != actor.email or record["source_kind"] not in {"GROUP_FACE", "KIOSK_FACE"}:
            raise SessionError("SOURCE_FORBIDDEN", "Only the original supervising teacher may import.", 403)
        _student(subject_id, student); _roster(session_id, student)
        captured = parse_instant(record["captured_at"])
        if captured > datetime.utcnow() + timedelta(seconds=30):
            raise ValueError("Capture time is in the future.")
        status = checkin_window(captured, session.starts_at, session.ends_at)
        if status not in {"ON_TIME", "LATE"} or session.opened_at is None or captured < session.opened_at:
            raise SessionError("SOURCE_OUTSIDE_SESSION", "Local capture does not belong to this session window.", 409)
        _lock_event("source:"+source)
        saved = db.session.get(LocalAttendanceImport, source)
        if saved:
            if saved.session_id != session_id or saved.student_id != student or saved.actor_id != actor.admin_id or saved.body_sha256 != digest(record):
                raise SessionError("SOURCE_CONFLICT", "Local source already bound elsewhere.", 409)
            prepared.append((record, captured, status, True)); continue
        if db.session.get(SessionResult, (session_id, student)) is not None:
            raise SessionError("RESULT_CONFLICT", "Existing result requires a reasoned correction.", 409)
        prepared.append((record, captured, status, False))
    for record, captured, status, exists in prepared:
        if exists:
            continue
        student = record["student_id"]
        row = SessionResult(session_id=session_id, student_id=student, status=status, method="FACE", version=1)
        db.session.add(row); db.session.flush()
        result_event = str(uuid4())
        db.session.add(SessionResultEvent(event_id=result_event, session_id=session_id, student_id=student,
            actor_id=actor.admin_id, reason="Reviewed Local supervised Face import; source="+record["source_event_id"],
            before_status=None, before_method=None, after_status=status, after_method="FACE", version=1))
        db.session.add(LocalAttendanceImport(source_event_id=record["source_event_id"], session_id=session_id,
            student_id=student, actor_id=actor.admin_id, source_actor=record["source_actor"],
            source_kind=record["source_kind"], captured_at=captured, body_sha256=digest(record)))
        _audit(actor, "LOCAL_FACE_IMPORT", "SESSION_RESULT_EVENT", result_event)
    response = {"event_id": event, "session_id": session_id, "source_event_ids": sorted(sources)}
    _save_receipt(event, actor, "LOCAL_IMPORT", session_id, data, response)
    db.session.commit()
    return _response(response, 201)


def student_endpoint(view):
    @wraps(view)
    @require_student
    def wrapped(*args, **kwargs):
        try:
            return view(*args, **kwargs)
        except (ValueError, SessionError) as exc:
            db.session.rollback()
            return error_response(exc.code if isinstance(exc, SessionError) else "VALIDATION_ERROR",
                                  exc.message if isinstance(exc, SessionError) else str(exc),
                                  exc.status if isinstance(exc, SessionError) else 422)
    return wrapped


def _own_lock(subject):
    # Course -> Student -> account ordering matches current QR prepare/commit.
    course = Subject.query.filter_by(subject_id=subject, deleted_at=None).populate_existing().with_for_update().first()
    if not course:
        raise SessionError("NOT_FOUND", "Course not found.", 404)
    original = g.current_student_account
    _student(subject, original.student_id)
    account = StudentAccount.query.filter_by(account_id=original.account_id).populate_existing().with_for_update(of=StudentAccount).first()
    if not valid_student_session(g.student_token_payload, account):
        raise SessionError("INVALID_TOKEN", "Student session ended.", 401)
    return account


@collaboration_bp.post("/student/me/exceptions")
@student_endpoint
def submit_exception():
    if request.content_length is None or request.content_length > 280000:
        raise SessionError("UPLOAD_TOO_LARGE", "Bounded evidence upload required.", 413)
    fields = {"request_id", "subject_id", "session_id", "kind", "reason"}
    if set(request.form) != fields or set(request.files) != {"photo"} or any(len(request.form.getlist(k)) != 1 for k in fields) or len(request.files.getlist("photo")) != 1:
        raise ValueError("Invalid exception form.")
    values = request.form.to_dict()
    ident = _uuid(values["request_id"])
    subject, session_id = values["subject_id"], _uuid(values["session_id"])
    if not 1 <= len(subject) <= 255 or values["kind"] not in {"ATTENDANCE", "FACE_UPDATE"}:
        raise ValueError("Invalid exception kind/course.")
    reason = note(values["reason"])
    account = _own_lock(subject)
    session = _session(subject, session_id)
    _roster(session_id, account.student_id)
    _lock_event("exception:"+ident)
    photo = request.files["photo"].read(262145)
    if not 100 <= len(photo) <= 262144:
        raise ValueError("Evidence must be 100 bytes to 256KiB.")
    fingerprint = digest({**values, "photo": hashlib.sha256(photo).hexdigest()})
    existing = db.session.get(RemoteException, ident)
    if existing:
        if existing.account_id != account.account_id or existing.body_sha256 != fingerprint:
            raise SessionError("REQUEST_CONFLICT", "Request ID reused.", 409)
        return _response(existing.to_dict())
    if session.state != "OPEN":
        raise SessionError("SESSION_CONFLICT", "Select an open session.", 409)
    # Locking account serializes the bound, including concurrent requests.
    pending = RemoteException.query.outerjoin(RemoteExceptionDecision,
        RemoteExceptionDecision.request_id == RemoteException.request_id).filter(
        RemoteException.account_id == account.account_id, RemoteException.session_id == session_id,
        RemoteExceptionDecision.request_id.is_(None)).count()
    if pending >= 3:
        raise SessionError("TOO_MANY_PENDING", "Review pending requests before sending more.", 429)
    try:
        with Image.open(BytesIO(photo)) as image:
            if image.format not in {"JPEG", "PNG"} or not 32 <= image.width <= 1024 or not 32 <= image.height <= 1024:
                raise ValueError("Evidence image dimensions must be 32-1024.")
            image.load()
            output = BytesIO(); image.convert("RGB").save(output, "JPEG", quality=80)
            clean = output.getvalue()
    except (OSError, UnidentifiedImageError, Image.DecompressionBombError):
        raise ValueError("Invalid evidence image.") from None
    if len(clean) > 262144:
        raise ValueError("Evidence image is too large after normalization.")
    row = RemoteException(request_id=ident, account_id=account.account_id, student_id=account.student_id,
        subject_id=subject, session_id=session_id, kind=values["kind"], reason=reason,
        evidence=clean, evidence_sha256=hashlib.sha256(clean).hexdigest(), body_sha256=fingerprint)
    db.session.add(row)
    db.session.add(AuditEvent(request_id=str(uuid4()), actor_type="STUDENT", actor_id=account.account_id,
        action="EXCEPTION_SUBMIT", target_type="REMOTE_EXCEPTION", target_id=ident, result="SUCCESS"))
    db.session.commit()
    return _response(row.to_dict(), 201)


def _page(query):
    if set(request.args) - {"offset"}:
        raise ValueError("Unsupported filter.")
    try:
        offset = int(request.args.get("offset", "0"))
    except ValueError:
        raise ValueError("Invalid offset.") from None
    if not 0 <= offset <= 100000:
        raise ValueError("Invalid offset.")
    rows = query.order_by(RemoteException.created_at.desc(), RemoteException.request_id).offset(offset).limit(21).all()
    return _response({"items": [row.to_dict() for row in rows[:20]], "offset": offset, "has_more": len(rows) > 20})


@collaboration_bp.get("/student/me/exceptions")
@student_endpoint
def own_exceptions():
    return _page(RemoteException.query.filter_by(account_id=g.current_student_account.account_id))


@collaboration_bp.get("/subjects/<subject_id>/exceptions")
@session_endpoint
def teacher_exceptions(subject_id):
    _course(subject_id)
    return _page(RemoteException.query.filter_by(subject_id=subject_id))


@collaboration_bp.get("/subjects/<subject_id>/exceptions/<request_id>/evidence")
@session_endpoint
def exception_evidence(subject_id, request_id):
    _, actor = _course(subject_id)
    row = RemoteException.query.filter_by(request_id=request_id, subject_id=subject_id).first()
    if row is None:
        raise SessionError("NOT_FOUND", "Request not found.", 404)
    if hashlib.sha256(row.evidence).hexdigest() != row.evidence_sha256:
        raise SessionError("EVIDENCE_CORRUPT", "Evidence integrity failed.", 409)
    _audit(actor, "EXCEPTION_EVIDENCE_VIEW", "REMOTE_EXCEPTION", request_id)
    db.session.commit()
    return Response(row.evidence, mimetype="image/jpeg", headers={"Cache-Control": "no-store", "X-Content-Type-Options": "nosniff"})


@collaboration_bp.post("/subjects/<subject_id>/exceptions/<request_id>/decision")
@session_endpoint
def decide_exception(subject_id, request_id):
    data = _body({"event_id", "decision", "note", "status", "expected_result_version", "expected_session_version"})
    event = _uuid(data["event_id"])
    if data["decision"] not in {"APPROVED", "REJECTED"}:
        raise ValueError("Invalid decision.")
    explanation = note(data["note"])
    _, actor = _course(subject_id)
    row = RemoteException.query.filter_by(request_id=request_id, subject_id=subject_id).populate_existing().with_for_update().first()
    if row is None:
        raise SessionError("NOT_FOUND", "Request not found.", 404)
    session = _session(subject_id, row.session_id)
    prior = _receipt(event, actor, "EXCEPTION_DECISION", request_id, data)
    if prior:
        return _response(prior)
    if db.session.get(RemoteExceptionDecision, request_id):
        raise SessionError("DECISION_CONFLICT", "Request already decided.", 409)
    if data["decision"] == "APPROVED":
        _open(session, data["expected_session_version"])
        _student(subject_id, row.student_id); _roster(row.session_id, row.student_id)
        if row.kind == "ATTENDANCE":
            if data["status"] not in {"ON_TIME", "LATE", "EXCUSED", "ABSENT"}:
                raise ValueError("Explicit attendance status required.")
            result = db.session.get(SessionResult, (row.session_id, row.student_id))
            version = result.version if result else 0
            if version != number(data["expected_result_version"]):
                raise SessionError("RESULT_CONFLICT", "Result changed; review again.", 409)
            before_status, before_method = (result.status, result.method) if result else (None, None)
            if not result:
                result = SessionResult(session_id=row.session_id, student_id=row.student_id)
                db.session.add(result)
            result.status, result.method, result.version = data["status"], "MANUAL", version+1
            result.updated_at = datetime.utcnow(); db.session.flush()
            db.session.add(SessionResultEvent(event_id=str(uuid4()), session_id=row.session_id,
                student_id=row.student_id, actor_id=actor.admin_id, reason="Exception "+request_id+": "+explanation[:900],
                before_status=before_status, before_method=before_method, after_status=result.status,
                after_method="MANUAL", version=result.version))
        elif data["status"] is not None:
            raise ValueError("Face-update approval never writes attendance/templates.")
    db.session.add(RemoteExceptionDecision(request_id=request_id, event_id=event, actor_id=actor.admin_id,
                                           decision=data["decision"], note=explanation))
    db.session.flush()
    response = row.to_dict()
    _save_receipt(event, actor, "EXCEPTION_DECISION", request_id, data, response)
    _audit(actor, "EXCEPTION_"+data["decision"], "REMOTE_EXCEPTION", request_id)
    db.session.commit()
    return _response(response, 201)
