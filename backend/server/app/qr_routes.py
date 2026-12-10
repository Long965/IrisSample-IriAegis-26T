"""Local-ready QR orchestration; capability stays off without trusted server verification."""
from datetime import datetime
from functools import wraps
from uuid import UUID, uuid4
import hashlib
import json
import secrets
import time

import sqlalchemy as sa
from flask import Blueprint, current_app, g, jsonify, request
from itsdangerous import URLSafeSerializer, BadSignature
from app import db
from app.auth import decode_jwt_token, extract_bearer_token, valid_student_session
from app.models import AuditEvent, Enrollment, SessionResult, SessionRoster, Student, StudentAccount, Subject
from app.qr_models import ClassroomContext, StudentQrExchange, StudentQrCommit
from app.routes import error_response, require_sync_access
from app.session_routes import SessionError, _course, _session, _body, session_endpoint, _audit
from app.session_policy import checkin_window
from app.student_routes import require_student
from app import attendance_context as context_rules
from app import qr_verification
from app import qr_limits
from app.face_recognition import InvalidFace, FaceUnavailable, MAX_UPLOAD_BYTES

qr_bp = Blueprint("student_qr", __name__)
PROTOCOL = "IRIAEGIS_QR_V1"


def now_ms():
    return int(time.time()*1000)


def _uuid(value):
    try:
        if not isinstance(value, str) or len(value) != 36:
            raise ValueError
        return str(UUID(value))
    except (ValueError, TypeError, AttributeError):
        raise ValueError("Invalid operation identifier") from None


def _response(value, status=200):
    response = jsonify(value)
    response.headers["Cache-Control"] = "no-store"
    return response, status


def _ready():
    key = current_app.config.get("SECRET_KEY")
    return isinstance(key, str) and len(key) >= 32 and qr_verification.available() and qr_limits.available()


def _limit(action, actor, scope, maximum):
    if not qr_limits.allow(action, actor, scope, maximum):
        raise SessionError("QR_RATE_LIMITED", "Too many requests or shared limiter unavailable; retry later.", 429)


def _require_ready():
    if not _ready():
        raise SessionError("QR_VERIFIER_UNAVAILABLE", "Trusted Face512/liveness integration is pending.", 503)


def _signer():
    return URLSafeSerializer(current_app.config["SECRET_KEY"], salt="iriaegis-qr-ticket-v1")


def _lock_event(event):
    db.session.execute(sa.text("SELECT pg_advisory_xact_lock(hashtextextended(:key,0))"), {"key": "qr:"+event})


def _effective(subject, session):
    row = db.session.get(ClassroomContext, "SESSION:"+session)
    if row is None:
        row = db.session.get(ClassroomContext, "SUBJECT:"+subject)
    if row is None:
        raise SessionError("CONTEXT_NOT_CONFIGURED", "Configure classroom context first.", 409)
    return row


def _policy(row):
    return {**row.policy, "version": row.version}


@qr_bp.route("/subjects/<subject_id>/context-policy", methods=["GET", "PUT"])
@qr_bp.route("/subjects/<subject_id>/sessions/<session_id>/context-policy", methods=["GET", "PUT"])
@session_endpoint
def configure_context(subject_id, session_id=None):
    _, actor = _course(subject_id)
    if session_id is not None:
        _session(subject_id, session_id)
    key = ("SESSION:"+session_id) if session_id else "SUBJECT:"+subject_id
    row = db.session.get(ClassroomContext, key)
    if request.method == "GET":
        if row is None:
            return _response({"configured": False, "version": 0, "policy": None})
        return _response({"configured": True, "version": row.version, "policy": _policy(row)})
    data = _body({"expected_version", "policy"})
    if type(data["expected_version"]) is not int or data["expected_version"] < 0:
        raise ValueError("Invalid policy version")
    clean = context_rules.policy(data["policy"])
    if data["expected_version"] != (row.version if row else 0):
        raise SessionError("POLICY_CONFLICT", "Policy changed; reload before saving.", 409)
    if row is None:
        row = ClassroomContext(scope_key=key, subject_id=subject_id, session_id=session_id, version=1, policy=clean)
        db.session.add(row)
    else:
        row.policy = clean
        row.version += 1
    _audit(actor, "CLASSROOM_CONTEXT_UPDATE", "CLASSROOM_CONTEXT", key)
    db.session.commit()
    return _response({"configured": True, "version": row.version, "policy": _policy(row)})


def _student_endpoint(view):
    @wraps(view)
    @require_student
    def wrapped(*args, **kwargs):
        try:
            return view(*args, **kwargs)
        except SessionError as exc:
            db.session.rollback()
            return error_response(exc.code, exc.message, exc.status)
        except ValueError:
            db.session.rollback()
            return error_response("VALIDATION_ERROR", "Invalid QR/context request.", 422)
        except (FaceUnavailable, InvalidFace) as exc:
            db.session.rollback()
            return error_response("QR_VERIFIER_UNAVAILABLE" if isinstance(exc, FaceUnavailable) else "QR_VERIFICATION_FAILED",
                                  "Verification unavailable or evidence rejected.", 503 if isinstance(exc, FaceUnavailable) else 422)
    return wrapped


@qr_bp.get("/attendance/qr/capabilities")
def capabilities():
    if not extract_bearer_token():
        return error_response("MISSING_TOKEN", "Authentication required.", 401)
    try:
        payload = decode_jwt_token(extract_bearer_token(), expected_type="access")
    except (ValueError, TypeError):
        return error_response("INVALID_TOKEN", "Authentication required.", 401)
    def body():
        return _response({"protocol": PROTOCOL, "enabled": _ready(),
                          "capture_contract": qr_verification.CAPTURE,
                          "verification_contract": qr_verification.VERIFICATION,
                          "context_contract": context_rules.CONTRACT})
    return (require_student(body) if payload.get("principal_type") == "student" else require_sync_access(body))()


@qr_bp.post("/subjects/<subject_id>/sessions/<session_id>/qr/tickets")
@session_endpoint
def issue_ticket(subject_id, session_id):
    data = _body({"expected_session_version"})
    subject, actor = _course(subject_id)
    session = _session(subject_id, session_id)
    if type(data["expected_session_version"]) is not int or session.state != "OPEN" or session.version != data["expected_session_version"]:
        raise SessionError("SESSION_CONFLICT", "Session changed or closed.", 409)
    _require_ready()
    _limit("ticket", actor.admin_id, session_id, 15)
    if not subject.instructor_id:
        raise SessionError("COURSE_UNASSIGNED", "Assign a teacher before issuing classroom tickets.", 409)
    policy = _effective(subject_id, session_id)
    now = now_ms()
    payload = {"s": session_id, "c": subject_id, "v": session.version, "i": subject.instructor_id,
               "p": policy.scope_key, "pv": policy.version, "exp": now+20000, "nonce": secrets.token_urlsafe(16)}
    return _response({"protocol": PROTOCOL, "subject_id": subject_id, "session_id": session_id,
                      "session_version": session.version, "ticket": _signer().dumps(payload),
                      "server_time_ms": now, "expires_at_ms": now+20000})


def _student_scope(subject_id, session_id, version, policy_key, policy_version, instructor=None):
    # Subject first serializes with configuration, lifecycle, enrollment and course reassignment.
    subject = Subject.query.filter_by(subject_id=subject_id).populate_existing().with_for_update().first()
    if subject is None or subject.deleted_at is not None or instructor is not None and subject.instructor_id != instructor:
        raise SessionError("SESSION_CONFLICT", "Course changed or unavailable.", 409)
    student = Student.query.filter_by(student_id=g.current_student_account.student_id).populate_existing().with_for_update().first()
    account = StudentAccount.query.filter_by(account_id=g.current_student_account.account_id).populate_existing().with_for_update().first()
    if student is None or student.deleted_at is not None or not valid_student_session(g.student_token_payload, account):
        raise SessionError("INVALID_TOKEN", "Student session changed.", 401)
    session = _session(subject_id, session_id)
    if session.state != "OPEN" or session.version != version:
        raise SessionError("SESSION_CONFLICT", "Session changed or closed.", 409)
    membership = db.session.get(Enrollment, (account.student_id, subject_id))
    if membership is None or membership.deleted_at is not None or db.session.get(SessionRoster, (session_id, account.student_id)) is None:
        raise SessionError("NOT_IN_ROSTER", "Student is not currently eligible.", 403)
    p = _effective(subject_id, session_id)
    if p.scope_key != policy_key or p.version != policy_version:
        raise SessionError("POLICY_CONFLICT", "Classroom policy changed; scan again.", 409)
    return session, p, account


@qr_bp.post("/student/me/qr-check-ins/prepare")
@_student_endpoint
def prepare():
    data = _body({"ticket", "client_event_id"})
    event = _uuid(data["client_event_id"])
    ticket = data["ticket"]
    if not isinstance(ticket, str) or not 32 <= len(ticket) <= 768:
        raise ValueError("Invalid ticket")
    _require_ready()
    try:
        payload = _signer().loads(ticket)
        if set(payload) != {"s", "c", "v", "i", "p", "pv", "exp", "nonce"} or type(payload["exp"]) is not int or now_ms() >= payload["exp"]:
            raise ValueError
    except (BadSignature, ValueError, TypeError):
        raise SessionError("QR_EXPIRED_OR_INVALID", "Scan a fresh classroom QR.", 422) from None
    _, policy, account = _student_scope(payload["c"], payload["s"], payload["v"], payload["p"], payload["pv"], payload["i"])
    _limit("prepare", account.account_id, payload["s"], 10)
    _lock_event(event)
    exchange = StudentQrExchange.query.filter_by(client_event_id=event).first()
    if exchange is not None:
        if (exchange.account_id != account.account_id or exchange.session_id != payload["s"] or exchange.session_version != payload["v"]
                or exchange.policy_key != policy.scope_key or exchange.policy_version != policy.version or now_ms() >= exchange.expires_at_ms):
            raise SessionError("EVENT_CONFLICT", "Operation identifier already used or expired.", 409)
    else:
        exchange = StudentQrExchange(exchange_id=str(uuid4()), client_event_id=event, account_id=account.account_id,
            student_id=account.student_id, subject_id=payload["c"], session_id=payload["s"], session_version=payload["v"],instructor_id=payload["i"],
            policy_key=policy.scope_key, policy_version=policy.version, expires_at_ms=now_ms()+90000)
        db.session.add(exchange)
    db.session.commit()
    return _response({"protocol": PROTOCOL, "verification_contract": qr_verification.VERIFICATION,
        "context_policy": _policy(policy), "student_id": account.student_id, "subject_id": exchange.subject_id,
        "session_id": exchange.session_id, "exchange_id": exchange.exchange_id, "client_event_id": event,
        "server_time_ms": now_ms(), "expires_at_ms": exchange.expires_at_ms})


def _receipt(exchange, commit):
    return {"protocol": PROTOCOL, "verification_contract": qr_verification.VERIFICATION, "recorded": True,
        "student_id": exchange.student_id, "subject_id": exchange.subject_id, "session_id": exchange.session_id,
        "exchange_id": exchange.exchange_id, "client_event_id": exchange.client_event_id, "method": "QR_FACE", "status": commit.status}


@qr_bp.post("/student/me/qr-check-ins")
@_student_endpoint
def commit():
    received = now_ms()
    if request.content_length is None or request.content_length > 2*1024*1024+65536:
        raise SessionError("PAYLOAD_TOO_LARGE", "QR request exceeds the bounded upload size.", 413)
    if set(request.form) != {"exchange_id", "client_event_id", "evidence_kind", "context"} or set(request.files) != {"photo"}:
        raise ValueError("Unsupported evidence fields")
    if any(len(request.form.getlist(k)) != 1 for k in request.form) or len(request.files.getlist("photo")) != 1:
        raise ValueError("Duplicate multipart fields")
    exchange_id, event = _uuid(request.form["exchange_id"]), _uuid(request.form["client_event_id"])
    if request.form["evidence_kind"] != qr_verification.CAPTURE or len(request.form["context"]) > 8192:
        raise ValueError("Unsupported capture contract")
    try:
        context = json.loads(request.form["context"])
    except (ValueError, TypeError):
        raise ValueError("Invalid context") from None
    if not isinstance(context, dict) or set(context) != {"policy_version", "signals"} or type(context["policy_version"]) is not int:
        raise ValueError("Invalid context binding")
    context_rules.evidence(context["signals"])
    exchange = db.session.get(StudentQrExchange, exchange_id)
    if exchange is None or exchange.account_id != g.current_student_account.account_id or exchange.client_event_id != event:
        raise SessionError("EXCHANGE_NOT_FOUND", "Own exchange required.", 404)
    session, policy, account = _student_scope(exchange.subject_id, exchange.session_id, exchange.session_version, exchange.policy_key, exchange.policy_version,exchange.instructor_id)
    _limit("commit", account.account_id, exchange.session_id, 10)
    _lock_event(event)
    maximum = min(MAX_UPLOAD_BYTES, 2*1024*1024)
    photo = request.files["photo"].stream.read(maximum+1)
    if not photo or len(photo) > maximum:
        raise ValueError("Invalid photo size")
    photo_hash = hashlib.sha256(photo).hexdigest()
    context_hash = hashlib.sha256(json.dumps(context, sort_keys=True, separators=(",", ":"), allow_nan=False).encode()).hexdigest()
    existing = db.session.get(StudentQrCommit, exchange_id)
    if existing is not None:
        if existing.photo_sha256 != photo_hash or existing.context_sha256 != context_hash:
            raise SessionError("EVENT_CONFLICT", "Retry evidence changed.", 409)
        return _response(_receipt(exchange, existing))
    if now_ms() >= exchange.expires_at_ms or context["policy_version"] != policy.version:
        raise SessionError("EXCHANGE_EXPIRED", "Exchange or policy expired; scan again.", 409)
    reason = context_rules.assess(policy.policy, context["signals"])
    if reason != "PASS":
        raise SessionError(reason, "Classroom context rejected: "+reason, 422)
    if db.session.get(SessionResult, (session.session_id, account.student_id)) is not None:
        raise SessionError("RESULT_CONFLICT", "Already recorded; teacher correction required.", 409)
    _require_ready()
    qr_verification.verify(exchange, photo)
    elapsed = max(0, now_ms()-received)
    final_signals = dict(context["signals"])
    for field in ("age_ms", "wifi_age_ms"):
        if final_signals.get(field) is not None:
            final_signals[field] += elapsed
    final_reason = context_rules.assess(policy.policy, final_signals)
    if final_reason != "PASS":
        raise SessionError(final_reason, "Context expired during verification; measure again.", 422)
    # Recheck time/window after expensive inference, while all authorization rows stay locked.
    now = datetime.utcnow()
    if now_ms() >= exchange.expires_at_ms:
        raise SessionError("EXCHANGE_EXPIRED", "Exchange expired during verification.", 409)
    status = checkin_window(now, session.starts_at, session.ends_at)
    if status not in {"ON_TIME", "LATE"}:
        raise SessionError("OUTSIDE_CHECKIN_WINDOW", "Outside attendance window.", 409)
    db.session.add(SessionResult(session_id=session.session_id, student_id=account.student_id, status=status, method="FACE", version=1, updated_at=now))
    result = StudentQrCommit(exchange_id=exchange_id, client_event_id=event, session_id=session.session_id,
        student_id=account.student_id, status=status, photo_sha256=photo_hash, context_sha256=context_hash)
    db.session.add(result)
    db.session.add(AuditEvent(request_id=event, actor_type="STUDENT", actor_id=account.account_id,
        action="STUDENT_QR_FACE_COMMIT", target_type="QR_COMMIT", target_id=exchange_id, result="SUCCESS"))
    db.session.commit()
    return _response(_receipt(exchange, result), 201)
