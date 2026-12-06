import uuid as uuid_lib
from datetime import datetime
import sqlalchemy as sa
from pgvector.sqlalchemy import Vector
from app import db
from app.auth import is_sync_checkin_hash
from app.student_photos import encode_photo

global_sync_seq = db.Sequence("global_sync_seq", start=1)


def _format_dt(dt):
    if dt is None:
        return None
    if isinstance(dt, datetime):
        return dt.strftime("%Y-%m-%dT%H:%M:%SZ")
    return str(dt)


class SyncMetadataMixin:
    uuid = db.Column(
        db.String(255),
        unique=True,
        nullable=False,
        default=lambda: str(uuid_lib.uuid4()),
    )
    updated_at = db.Column(
        db.DateTime,
        nullable=False,
        default=datetime.utcnow,
        onupdate=datetime.utcnow,
        server_default=sa.text("CURRENT_TIMESTAMP"),
    )
    deleted_at = db.Column(db.DateTime, nullable=True)
    seq = db.Column(
        db.BigInteger,
        global_sync_seq,
        unique=True,
        nullable=False,
        index=True,
        server_default=sa.text("nextval('global_sync_seq')"),
    )


class Admin(db.Model, SyncMetadataMixin):
    __tablename__ = "admin"
    __table_args__ = (
        db.Index("uq_admin_admin_code_nonempty", "admin_code", unique=True,
                 postgresql_where=sa.text("admin_code IS NOT NULL AND admin_code <> ''")),
    )

    admin_id = db.Column(db.String(255), primary_key=True)
    email = db.Column(db.String(255), unique=True, nullable=False)
    password = db.Column(db.String(255), nullable=False)
    full_name = db.Column(db.String(255), nullable=False)
    date_of_birth = db.Column(db.String(50), nullable=True)
    phone = db.Column(db.String(50), nullable=True)
    gender = db.Column(db.String(50), nullable=True)
    photo_path = db.Column(db.Text, nullable=True)
    description = db.Column(db.Text, nullable=True)
    role = db.Column(db.String(50), nullable=False, default="ADMIN", server_default="ADMIN")
    admin_code = db.Column(db.String(100), nullable=True)
    is_active = db.Column(db.Boolean, nullable=False, default=True, server_default=sa.true())
    auth_version = db.Column(db.Integer, nullable=False, default=0, server_default="0")
    reset_token = db.Column(db.String(255), nullable=True)
    expire_at = db.Column(db.BigInteger, nullable=True)
    is_first_login = db.Column(db.Integer, default=1, server_default="1")
    has_iris = db.Column(db.Integer, default=0, server_default="0")
    face_embedding = db.Column(Vector(192), nullable=True)

    def to_dict(self, include_password=False):
        data = {
            "admin_id": self.admin_id,
            "email": self.email,
            "full_name": self.full_name,
            "date_of_birth": self.date_of_birth,
            "phone": self.phone,
            "gender": self.gender,
            "photo_path": self.photo_path,
            "description": self.description,
            "role": self.role,
            "admin_code": self.admin_code,
            "is_active": self.is_active,
            "expire_at": self.expire_at,
            "is_first_login": self.is_first_login,
            "has_iris": self.has_iris,
            "uuid": self.uuid,
            "updated_at": _format_dt(self.updated_at),
            "deleted_at": _format_dt(self.deleted_at),
            "seq": self.seq,
        }
        if include_password:
            data["password"] = self.password
        return data


class AdminLifecycleEvent(db.Model):
    __tablename__ = "admin_lifecycle_events"

    event_id = db.Column(db.String(36), primary_key=True, default=lambda: str(uuid_lib.uuid4()))
    request_id = db.Column(db.String(36), nullable=False, unique=True)
    actor_id = db.Column(db.String(255), db.ForeignKey("admin.admin_id", ondelete="RESTRICT"), nullable=False)
    target_id = db.Column(db.String(255), db.ForeignKey("admin.admin_id", ondelete="RESTRICT"), nullable=False)
    is_active = db.Column(db.Boolean, nullable=False)
    reason = db.Column(db.String(500), nullable=False)
    occurred_at = db.Column(db.DateTime, nullable=False, default=datetime.utcnow)


class AuditEvent(db.Model):
    """Committed server operations; deliberately excludes request/response payloads."""
    __tablename__ = "audit_events"

    event_id = db.Column(db.String(36), primary_key=True, default=lambda: str(uuid_lib.uuid4()))
    request_id = db.Column(db.String(36), nullable=False, index=True)
    actor_type = db.Column(db.String(16), nullable=False)
    actor_id = db.Column(db.String(255), nullable=False)
    action = db.Column(db.String(64), nullable=False)
    target_type = db.Column(db.String(32), nullable=False)
    target_id = db.Column(db.String(255), nullable=False)
    result = db.Column(db.String(16), nullable=False)
    occurred_at = db.Column(db.DateTime, nullable=False, default=datetime.utcnow, index=True)


class Subject(db.Model, SyncMetadataMixin):
    __tablename__ = "subjects"

    subject_id = db.Column(db.String(255), primary_key=True)
    subject_name = db.Column(db.String(255), nullable=False)
    time_slot = db.Column(db.String(255), nullable=True)
    created_by = db.Column(
        db.String(255),
        db.ForeignKey("admin.admin_id", ondelete="SET NULL"),
        nullable=True,
    )
    instructor_id = db.Column(
        db.String(255),
        db.ForeignKey("admin.admin_id", ondelete="SET NULL"),
        nullable=True,
    )
    subject_status = db.Column(
        db.String(50),
        nullable=False,
        default="UNASSIGNED",
        server_default="UNASSIGNED",
    )
    created_at = db.Column(db.String(50), nullable=True)
    semester_start_date = db.Column(db.String(50), nullable=True)
    semester_end_date = db.Column(db.String(50), nullable=True)

    def to_dict(self):
        return {
            "subject_id": self.subject_id,
            "subject_name": self.subject_name,
            "time_slot": self.time_slot,
            "created_by": self.created_by,
            "instructor_id": self.instructor_id,
            "subject_status": self.subject_status,
            "created_at": self.created_at,
            "semester_start_date": self.semester_start_date,
            "semester_end_date": self.semester_end_date,
            "uuid": self.uuid,
            "updated_at": _format_dt(self.updated_at),
            "deleted_at": _format_dt(self.deleted_at),
            "seq": self.seq,
        }


class Student(db.Model, SyncMetadataMixin):
    __tablename__ = "students"

    student_id = db.Column(db.String(255), primary_key=True)
    full_name = db.Column(db.String(255), nullable=True)
    email = db.Column(db.String(255), nullable=True)
    phone = db.Column(db.String(50), nullable=True)
    photo_path = db.Column(db.Text, nullable=True)
    checkin_password = db.Column(db.String(255), nullable=True)
    face_embedding = db.Column(Vector(192), nullable=True)

    photo_data = db.Column(db.LargeBinary(), nullable=True)
    photo_deleted = db.Column(db.Boolean, nullable=False, default=False, server_default=db.text("false"))

    def to_dict(self, include_checkin_password=False, include_face_embedding=False, include_photo=False):
        data = {
            "student_id": self.student_id,
            "full_name": self.full_name,
            "email": self.email,
            "phone": self.phone,
            "photo_path": self.photo_path,
            "uuid": self.uuid,
            "updated_at": _format_dt(self.updated_at),
            "deleted_at": _format_dt(self.deleted_at),
            "seq": self.seq,
        }
        if include_checkin_password and is_sync_checkin_hash(self.checkin_password):
            data["checkin_password"] = self.checkin_password
        if include_face_embedding:
            data["face_embedding"] = ([float(v) for v in self.face_embedding]
                                      if self.face_embedding is not None else None)
        if include_photo:
            data.update(encode_photo(self.photo_data))
            data["photo_deleted"] = bool(self.photo_deleted)
        return data


class StudentAccount(db.Model):
    """Login identity linked to a student; never part of the offline sync tables."""
    __tablename__ = "student_accounts"

    account_id = db.Column(db.String(255), primary_key=True, default=lambda: str(uuid_lib.uuid4()))
    student_id = db.Column(db.String(255), db.ForeignKey("students.student_id", ondelete="CASCADE"),
                           unique=True, nullable=False)
    email = db.Column(db.String(255), unique=True, nullable=False)
    password = db.Column(db.String(255), nullable=False)
    reset_token = db.Column(db.String(255), nullable=True)
    expire_at = db.Column(db.BigInteger, nullable=True)
    deleted_at = db.Column(db.DateTime, nullable=True)
    student = db.relationship("Student", lazy="joined")

    def to_dict(self):
        # Explicit projection: no attendance credential, biometric data or reset token.
        return {"account_id": self.account_id, "student_id": self.student_id,
                "email": self.email, "full_name": self.student.full_name, "role": "STUDENT"}


class StudentFace512(db.Model):
    __tablename__ = "student_faces_512"

    student_id = db.Column(db.String(255), db.ForeignKey("students.student_id", ondelete="CASCADE"),
                           primary_key=True)
    embedding = db.Column(Vector(512), nullable=False)
    model_sha256 = db.Column(db.String(64), nullable=False)
    photo_sha256 = db.Column(db.String(64), nullable=False)


class Enrollment(db.Model, SyncMetadataMixin):
    __tablename__ = "enrollments"

    student_id = db.Column(
        db.String(255),
        db.ForeignKey("students.student_id", ondelete="CASCADE"),
        primary_key=True,
    )
    subject_id = db.Column(
        db.String(255),
        db.ForeignKey("subjects.subject_id", ondelete="CASCADE"),
        primary_key=True,
    )
    enrollment_status = db.Column(db.String(50), nullable=True)

    def to_dict(self):
        return {
            "student_id": self.student_id,
            "subject_id": self.subject_id,
            "enrollment_status": self.enrollment_status,
            "uuid": self.uuid,
            "updated_at": _format_dt(self.updated_at),
            "deleted_at": _format_dt(self.deleted_at),
            "seq": self.seq,
        }


class CheckinHistory(db.Model, SyncMetadataMixin):
    __tablename__ = "checkin_history"

    checkin_id = db.Column(db.Integer, primary_key=True, autoincrement=True)
    student_id = db.Column(
        db.String(255),
        db.ForeignKey("students.student_id", ondelete="CASCADE"),
        nullable=True,
    )
    subject_id = db.Column(
        db.String(255),
        db.ForeignKey("subjects.subject_id", ondelete="CASCADE"),
        nullable=True,
    )
    checkin_time = db.Column(db.String(50), nullable=True)
    checkin_date = db.Column(db.String(50), nullable=True)

    def to_dict(self):
        return {
            "checkin_id": self.checkin_id,
            "student_id": self.student_id,
            "subject_id": self.subject_id,
            "checkin_time": self.checkin_time,
            "checkin_date": self.checkin_date,
            "uuid": self.uuid,
            "updated_at": _format_dt(self.updated_at),
            "deleted_at": _format_dt(self.deleted_at),
            "seq": self.seq,
        }


class EmailRecipient(db.Model, SyncMetadataMixin):
    __tablename__ = "email_recipients"
    __table_args__ = (
        db.UniqueConstraint("subject_id", "email_address", name="unique_subject_email"),
    )

    email_id = db.Column(db.Integer, primary_key=True, autoincrement=True)
    subject_id = db.Column(
        db.String(255),
        db.ForeignKey("subjects.subject_id", ondelete="CASCADE"),
        nullable=False,
    )
    email_address = db.Column(db.String(255), nullable=False)
    recipient_name = db.Column(db.String(255), nullable=True)
    added_date = db.Column(db.String(50), nullable=True)
    is_selected = db.Column(db.Boolean, default=True, server_default=sa.text("TRUE"))

    def to_dict(self):
        return {
            "email_id": self.email_id,
            "subject_id": self.subject_id,
            "email_address": self.email_address,
            "recipient_name": self.recipient_name,
            "added_date": self.added_date,
            "is_selected": self.is_selected,
            "uuid": self.uuid,
            "updated_at": _format_dt(self.updated_at),
            "deleted_at": _format_dt(self.deleted_at),
            "seq": self.seq,
        }


class AttendanceSession(db.Model):
    """Authoritative sessions; deliberately separate from legacy daily history."""
    __tablename__ = "attendance_sessions"
    __table_args__ = (
        db.CheckConstraint("state IN ('DRAFT','OPEN','CLOSED')", name="ck_session_state"),
        db.CheckConstraint("ends_at > starts_at", name="ck_session_interval"),
        db.CheckConstraint("version >= 0", name="ck_session_version"),
        db.Index("ix_session_subject_start", "subject_id", "starts_at", "session_id"),
    )
    session_id = db.Column(db.String(36), primary_key=True)
    subject_id = db.Column(db.String(255), db.ForeignKey("subjects.subject_id", ondelete="RESTRICT"), nullable=False)
    title = db.Column(db.String(200), nullable=False)
    starts_at = db.Column(db.DateTime, nullable=False)
    ends_at = db.Column(db.DateTime, nullable=False)
    state = db.Column(db.String(10), nullable=False, default="DRAFT")
    version = db.Column(db.Integer, nullable=False, default=0)
    created_by = db.Column(db.String(255), db.ForeignKey("admin.admin_id", ondelete="RESTRICT"), nullable=False)
    created_at = db.Column(db.DateTime, nullable=False, default=datetime.utcnow)
    opened_at = db.Column(db.DateTime, nullable=True)
    closed_at = db.Column(db.DateTime, nullable=True)

    def to_dict(self):
        return {"session_id": self.session_id, "subject_id": self.subject_id,
                "title": self.title, "starts_at": _format_dt(self.starts_at),
                "ends_at": _format_dt(self.ends_at), "state": self.state,
                "version": self.version, "created_by": self.created_by,
                "created_at": _format_dt(self.created_at),
                "opened_at": _format_dt(self.opened_at), "closed_at": _format_dt(self.closed_at)}


class SessionRoster(db.Model):
    __tablename__ = "session_roster"
    session_id = db.Column(db.String(36), db.ForeignKey("attendance_sessions.session_id", ondelete="RESTRICT"), primary_key=True)
    student_id = db.Column(db.String(255), db.ForeignKey("students.student_id", ondelete="RESTRICT"), primary_key=True)
    # Snapshot names survive profile edits; never include biometric/credential fields.
    student_name = db.Column(db.String(255), nullable=True)


class SessionStateEvent(db.Model):
    __tablename__ = "session_state_events"
    __table_args__ = (db.UniqueConstraint("session_id", "version", name="uq_session_state_version"),)
    event_id = db.Column(db.String(36), primary_key=True, default=lambda: str(uuid_lib.uuid4()))
    session_id = db.Column(db.String(36), db.ForeignKey("attendance_sessions.session_id", ondelete="RESTRICT"), nullable=False)
    actor_id = db.Column(db.String(255), db.ForeignKey("admin.admin_id", ondelete="RESTRICT"), nullable=False)
    from_state = db.Column(db.String(10), nullable=False)
    to_state = db.Column(db.String(10), nullable=False)
    version = db.Column(db.Integer, nullable=False)
    occurred_at = db.Column(db.DateTime, nullable=False, default=datetime.utcnow)


class SessionResult(db.Model):
    """One current projection per frozen roster entry; every edit is audited."""
    __tablename__ = "session_results"
    __table_args__ = (
        db.ForeignKeyConstraint(["session_id", "student_id"],
                                ["session_roster.session_id", "session_roster.student_id"], ondelete="RESTRICT"),
        db.CheckConstraint("status IN ('ON_TIME','LATE','ABSENT','EXCUSED')", name="ck_result_status"),
        db.CheckConstraint("method IN ('MANUAL','FACE','IRIS')", name="ck_result_method"),
        db.CheckConstraint("version >= 1", name="ck_result_version"),
    )
    session_id = db.Column(db.String(36), primary_key=True)
    student_id = db.Column(db.String(255), primary_key=True)
    status = db.Column(db.String(10), nullable=False)
    method = db.Column(db.String(10), nullable=False)
    version = db.Column(db.Integer, nullable=False)
    updated_at = db.Column(db.DateTime, nullable=False, default=datetime.utcnow)

    def to_dict(self):
        return {"session_id": self.session_id, "student_id": self.student_id,
                "status": self.status, "method": self.method, "version": self.version,
                "updated_at": _format_dt(self.updated_at)}


class SessionResultEvent(db.Model):
    """Append-only application audit, including the original manual entry."""
    __tablename__ = "session_result_events"
    __table_args__ = (
        db.ForeignKeyConstraint(["session_id", "student_id"],
                                ["session_results.session_id", "session_results.student_id"], ondelete="RESTRICT"),
        db.UniqueConstraint("session_id", "student_id", "version", name="uq_result_event_version"),
    )
    event_id = db.Column(db.String(36), primary_key=True)
    session_id = db.Column(db.String(36), nullable=False)
    student_id = db.Column(db.String(255), nullable=False)
    actor_id = db.Column(db.String(255), db.ForeignKey("admin.admin_id", ondelete="RESTRICT"), nullable=False)
    reason = db.Column(db.String(1000), nullable=False)
    before_status = db.Column(db.String(10), nullable=True)
    before_method = db.Column(db.String(10), nullable=True)
    after_status = db.Column(db.String(10), nullable=False)
    after_method = db.Column(db.String(10), nullable=False)
    version = db.Column(db.Integer, nullable=False)
    occurred_at = db.Column(db.DateTime, nullable=False, default=datetime.utcnow)

    def to_dict(self):
        return {"event_id": self.event_id, "session_id": self.session_id,
                "student_id": self.student_id,
                "actor_id": self.actor_id, "reason": self.reason,
                "before_status": self.before_status, "before_method": self.before_method,
                "after_status": self.after_status, "after_method": self.after_method,
                "version": self.version, "occurred_at": _format_dt(self.occurred_at)}

