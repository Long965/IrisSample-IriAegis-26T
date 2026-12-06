"""Server-authoritative staff account lifecycle; no generic-sync status writes."""
from datetime import date, datetime, timedelta
from uuid import uuid4

import sqlalchemy as sa
from flask import Blueprint, g, jsonify, request
from sqlalchemy.exc import SQLAlchemyError

from app import db
from app.auth import valid_admin_session
from app.models import Admin, AdminLifecycleEvent, AuditEvent, SessionResultEvent, SessionStateEvent
from app.routes import error_response, require_sync_access

admin_bp = Blueprint("admin_lifecycle", __name__)


def _audit_metadata(row):
    keys = ("actor_type", "actor_id", "action", "target_type", "target_id", "result", "request_id")
    return {**{key: getattr(row, key) for key in keys}, "event_id": row.event_id,
            "occurred_at": row.occurred_at.isoformat() + "Z"}


@admin_bp.get("/audit-events/<event_id>")
@require_sync_access
def audit_event_detail(event_id):
    """Resolve immutable history explicitly; never serialize arbitrary target models."""
    if g.current_admin.role != "SUPER_ADMIN":
        return error_response("FORBIDDEN", "Super Admin required.", 403)
    if request.args:
        return error_response("VALIDATION_ERROR", "Unsupported audit detail parameters.", 422)
    row = db.session.get(AuditEvent, event_id)
    if row is None:
        return error_response("NOT_FOUND", "Audit event not found.", 404)
    detail = None
    # Legacy metadata without a matching history remains readable, without inventing details.
    if row.actor_type == "ADMIN" and row.result == "SUCCESS":
        if row.target_type == "ADMIN_LIFECYCLE_EVENT" and row.action in {"ADMIN_ENABLE", "ADMIN_DISABLE"}:
            history = db.session.get(AdminLifecycleEvent, row.target_id)
            if (history is not None and history.actor_id == row.actor_id
                    and history.request_id == row.request_id
                    and history.is_active == (row.action == "ADMIN_ENABLE")):
                detail = {"admin_id": history.target_id, "is_active": history.is_active,
                          "reason": history.reason}
        elif row.target_type == "SESSION_STATE_EVENT" and row.action in {
                "SESSION_OPEN", "SESSION_CLOSED", "SESSION_REOPEN"}:
            history = db.session.get(SessionStateEvent, row.target_id)
            if history is not None and history.actor_id == row.actor_id:
                expected = ("SESSION_REOPEN" if history.from_state == "CLOSED" and history.to_state == "OPEN"
                            else "SESSION_" + history.to_state)
                if row.action == expected:
                    detail = {"session_id": history.session_id, "from_state": history.from_state,
                              "to_state": history.to_state, "version": history.version}
        elif row.target_type == "SESSION_RESULT_EVENT" and row.action in {
                "SESSION_RESULT_CORRECT", "SESSION_FACE_ASSERT"}:
            history = db.session.get(SessionResultEvent, row.target_id)
            if history is not None and history.actor_id == row.actor_id and (
                    (row.action == "SESSION_FACE_ASSERT" and history.after_method == "FACE")
                    or (row.action == "SESSION_RESULT_CORRECT" and history.after_method == "MANUAL")):
                keys = ("session_id", "student_id", "reason", "before_status", "before_method",
                        "after_status", "after_method", "version")
                detail = {key: getattr(history, key) for key in keys}
    response = jsonify({"event": _audit_metadata(row), "detail": detail})
    response.headers["Cache-Control"] = "no-store"
    return response


@admin_bp.get("/audit-events")
@require_sync_access
def list_audit_events():
    """Super Admin only; project metadata explicitly, never operation payloads."""
    if g.current_admin.role != "SUPER_ADMIN":
        return error_response("FORBIDDEN", "Super Admin required.", 403)
    fields = {"actor_type": 16, "actor_id": 255, "action": 64,
              "target_type": 32, "target_id": 255, "result": 16, "request_id": 36}
    args = request.args
    try:
        if set(args) - (set(fields) | {"limit", "offset", "date_from", "date_to"}):
            raise ValueError("Unknown audit filter.")
        if any(len(args.getlist(key)) != 1 for key in args):
            raise ValueError("Repeated audit filter.")
        pages = {}
        for key, default, lower, upper in (("limit", "100", 1, 100),
                                            ("offset", "0", 0, 2147483647)):
            value = args.get(key, default)
            if not value.isascii() or not value.isdecimal() or len(value) > 10:
                raise ValueError("Invalid pagination.")
            pages[key] = int(value)
            if not lower <= pages[key] <= upper:
                raise ValueError("Invalid pagination.")
        query = AuditEvent.query
        for key, maximum in fields.items():
            if key in args:
                value = args[key]
                if not value.strip() or len(value) > maximum or any(ord(c) < 32 or ord(c) == 127 for c in value):
                    raise ValueError("Invalid audit filter.")
                query = query.filter(getattr(AuditEvent, key) == value)
        dates = {}
        for key in ("date_from", "date_to"):
            if key in args:
                value = args[key]
                parsed = date.fromisoformat(value)
                if parsed.isoformat() != value:
                    raise ValueError("Dates must use YYYY-MM-DD in UTC.")
                dates[key] = datetime.combine(parsed, datetime.min.time())
        if dates.get("date_from", datetime.min) > dates.get("date_to", datetime.max):
            raise ValueError("Invalid date range.")
        if "date_from" in dates:
            query = query.filter(AuditEvent.occurred_at >= dates["date_from"])
        if "date_to" in dates:
            query = query.filter(AuditEvent.occurred_at < dates["date_to"] + timedelta(days=1))
    except (ValueError, OverflowError):
        return error_response("VALIDATION_ERROR", "Invalid audit filters or pagination.", 422)
    total = query.count()
    rows = query.order_by(AuditEvent.occurred_at.desc(), AuditEvent.event_id.desc()).offset(
        pages["offset"]).limit(pages["limit"]).all()
    items = [_audit_metadata(row) for row in rows]
    response = jsonify({"items": items, "total": total, **pages, "count": len(items),
                        "has_more": pages["offset"] + len(items) < total})
    response.headers["Cache-Control"] = "no-store"
    return response


@admin_bp.post("/admins/<admin_id>/status")
@require_sync_access
def change_admin_status(admin_id):
    if g.current_admin.role != "SUPER_ADMIN":
        return error_response("FORBIDDEN", "Super Admin required.", 403)
    data = request.get_json(silent=True)
    if (not isinstance(data, dict) or set(data) != {"is_active", "reason"}
            or type(data.get("is_active")) is not bool
            or not isinstance(data.get("reason"), str)
            or not data["reason"].strip() or len(data["reason"]) > 500
            or any(ord(c) < 32 or ord(c) == 127 for c in data["reason"])):
        return error_response("VALIDATION_ERROR", "Boolean status and a reason of 1–500 characters required.", 422)
    try:
        # Same lock and row order as generic staff sync and CSV imports.
        db.session.execute(sa.text("SELECT pg_advisory_xact_lock(78112601)"))
        rows = Admin.query.filter(Admin.admin_id.in_({g.current_admin.admin_id, admin_id})).order_by(
            Admin.admin_id).populate_existing().with_for_update().all()
        actor = next((a for a in rows if a.admin_id == g.current_admin.admin_id), None)
        if not valid_admin_session(g.current_admin_token_payload, actor):
            db.session.rollback()
            return error_response("INVALID_TOKEN", "Session expired.", 401)
        target = next((a for a in rows if a.admin_id == admin_id and a.deleted_at is None), None)
        if target is None:
            db.session.rollback()
            return error_response("NOT_FOUND", "Account not found.", 404)
        if target.is_active == data["is_active"]:
            result = target.to_dict()
            db.session.rollback()
            return jsonify({"admin": result, "changed": False})
        if (not data["is_active"] and target.role == "SUPER_ADMIN"
                and Admin.query.filter_by(role="SUPER_ADMIN", deleted_at=None, is_active=True).count() <= 1):
            db.session.rollback()
            return error_response("LAST_SUPER_ADMIN", "Cannot disable the last active Super Admin.", 409)
        target.is_active = data["is_active"]
        target.auth_version += 1
        target.reset_token = None
        target.expire_at = None
        target.updated_at = datetime.utcnow()
        target.seq = db.session.execute(sa.text("SELECT nextval('global_sync_seq')")).scalar_one()
        request_id = str(uuid4())
        history_id = str(uuid4())
        db.session.add(AdminLifecycleEvent(event_id=history_id, request_id=request_id, actor_id=actor.admin_id,
            target_id=target.admin_id, is_active=target.is_active, reason=data["reason"].strip()))
        db.session.add(AuditEvent(request_id=request_id, actor_type="ADMIN", actor_id=actor.admin_id,
            action="ADMIN_ENABLE" if target.is_active else "ADMIN_DISABLE",
            target_type="ADMIN_LIFECYCLE_EVENT", target_id=history_id, result="SUCCESS"))
        db.session.commit()
        return jsonify({"admin": target.to_dict(), "changed": True})
    except SQLAlchemyError:
        db.session.rollback()
        return error_response("DATABASE_ERROR", "Account status could not be saved.", 500)
