"""Canonical sync input and authorization shared by every repository caller."""
from app.models import Admin, Subject, Student, Enrollment, CheckinHistory, EmailRecipient


def canonical_sync_payload(payload):
    from app.repositories.sync_repository import TABLE_NAME_ALIASES
    if not isinstance(payload, dict):
        raise ValueError("Dữ liệu đồng bộ phải là object JSON.")
    source = payload.get("changes", payload)
    if isinstance(source, list):
        changes = []
        for row in source:
            if not isinstance(row, dict):
                raise ValueError("Mỗi thay đổi phải là object JSON.")
            table = TABLE_NAME_ALIASES.get(str(row.get("table_name") or "").strip().lower())
            operation = str(row.get("operation") or "UPSERT").strip().upper()
            if table is None or operation not in {"INSERT", "UPDATE", "UPSERT", "DELETE"}:
                raise ValueError("Bảng hoặc thao tác đồng bộ không hợp lệ.")
            if not isinstance(row.get("payload", {}), dict):
                raise ValueError("Nội dung thay đổi phải là object JSON.")
            if row.get("payload", {}).get("deleted_at"):
                operation = "DELETE"
            changes.append({**row, "table_name": table[0], "operation": operation})
        return {**payload, "changes": changes}
    if not isinstance(source, dict):
        raise ValueError("Danh sách thay đổi không hợp lệ.")
    canonical = {}
    for name, rows in source.items():
        if name in {"device_id", "client_timestamp"}:
            continue
        table = TABLE_NAME_ALIASES.get(str(name).strip().lower())
        if table is None or table[0] in canonical:
            raise ValueError("Tên bảng không hợp lệ hoặc bị lặp.")
        if rows is None:
            rows = []
        if not isinstance(rows, list) or any(not isinstance(row, dict) for row in rows):
            raise ValueError("Bản ghi đồng bộ phải là danh sách object JSON.")
        canonical[table[0]] = [dict(row) for row in rows]
    return {"changes": canonical}


def sync_rows(payload):
    changes = payload["changes"]
    if isinstance(changes, list):
        for row in changes:
            yield row["table_name"], row["operation"], row.get("payload", {}), row.get("uuid")
    else:
        for table, rows in changes.items():
            for row in rows:
                yield table, "DELETE" if row.get("deleted_at") else "UPSERT", row, row.get("uuid")


def authorize_sync_push(payload, actor):
    from app.repositories.sync_repository import SyncRepository
    if actor is None or actor.deleted_at is not None or actor.role not in {"ADMIN", "SUPER_ADMIN"}:
        raise PermissionError("Tài khoản không có quyền đồng bộ.")
    requested = list(sync_rows(payload))
    # Acquire all daily attendance keys in a stable order before any lookup.
    # Devices may submit the same multi-student batch in opposite orders.
    import sqlalchemy as sa
    from app import db
    daily_keys = {repr((record['student_id'], record['subject_id'], record['checkin_date']))
                  for table, _, record, _ in requested if table == 'checkin_history'
                  and all(record.get(key) for key in ('student_id', 'subject_id', 'checkin_date'))}
    for identity in sorted(daily_keys):
        db.session.execute(sa.text('SELECT pg_advisory_xact_lock(hashtextextended(:identity,0))'),
                           {'identity': identity})
    models = {"admin": Admin, "subjects": Subject, "students": Student,
              "enrollments": Enrollment, "checkin_history": CheckinHistory,
              "email_recipients": EmailRecipient}
    keys = {"admin": ("admin_id",), "subjects": ("subject_id",), "students": ("student_id",),
            "enrollments": ("student_id", "subject_id"),
            "checkin_history": ("student_id", "subject_id"), "email_recipients": ("subject_id", "email_address")}
    # Hold the rows on which authorization depends through the write transaction.
    # Refresh ORM identities after waiting: the route may have read an older role,
    # credential, course assignment or membership before these locks were taken.
    from app.auth import _credential_stamp, valid_admin_session
    expected_session = {'auth_stamp': _credential_stamp(actor), 'sub': actor.admin_id,
                        'role': actor.role, 'principal_type': 'admin'}
    admin_ids = {actor.admin_id}
    admin_uuids, subject_ids, student_ids = set(), set(), set()
    if any(table == 'admin' for table, _, _, _ in requested):
        db.session.execute(sa.text('SELECT pg_advisory_xact_lock(78112601)'))
    for table, _, record, row_uuid in requested:
        if table == 'subjects' and record.get('instructor_id') is not None:
            instructor_id = record['instructor_id']
            if not isinstance(instructor_id, str) or not instructor_id.strip():
                raise ValueError('Invalid instructor ID.')
            # Lock staff before courses, as account status changes do. Validate
            # after parent writes so same-batch staff creation remains supported.
            admin_ids.add(instructor_id)
        if table == 'admin':
            if record.get('admin_id'):
                admin_ids.add(record['admin_id'])
            if row_uuid or record.get('uuid'):
                admin_uuids.add(row_uuid or record['uuid'])
        if record.get('subject_id'):
            subject_ids.add(record['subject_id'])
        if record.get('student_id'):
            student_ids.add(record['student_id'])
        existing = SyncRepository._find_existing(table, models[table],
            {**record, **({'uuid': row_uuid} if row_uuid else {})})
        if existing is not None:
            if getattr(existing, 'subject_id', None):
                subject_ids.add(existing.subject_id)
            if getattr(existing, 'student_id', None):
                student_ids.add(existing.student_id)
    Admin.query.filter(sa.or_(Admin.admin_id.in_(admin_ids), Admin.uuid.in_(admin_uuids))).order_by(
        Admin.admin_id).populate_existing().with_for_update().all()
    if not valid_admin_session(expected_session, actor):
        raise PermissionError('Phiên đồng bộ đã hết hiệu lực. Vui lòng đăng nhập lại.')
    Subject.query.filter(sa.or_(Subject.subject_id.in_(subject_ids),
        Subject.instructor_id == actor.admin_id)).order_by(Subject.subject_id).populate_existing().with_for_update().all()
    Student.query.filter(Student.student_id.in_(student_ids)).order_by(
        Student.student_id).populate_existing().with_for_update().all()
    Enrollment.query.filter(Enrollment.student_id.in_(student_ids)).order_by(
        Enrollment.student_id, Enrollment.subject_id).populate_existing().with_for_update().all()
    assigned = {row.subject_id for row in Subject.query.filter_by(
        instructor_id=actor.admin_id, deleted_at=None).all()}
    assigned.update(record.get("subject_id") for table, op, record, _ in requested
                    if table == "subjects" and op != "DELETE" and record.get("instructor_id") == actor.admin_id)
    pending_memberships = {(record.get("student_id"), record.get("subject_id"))
                           for table, op, record, _ in requested
                           if table == "enrollments" and op != "DELETE"}
    for table, operation, record, row_uuid in requested:
        if table == "admin" and any(key in record for key in ("is_active", "auth_version")):
            raise PermissionError("Account status must use the lifecycle endpoint.")
        if table == "admin" and record.get("role", "ADMIN") not in {"ADMIN", "SUPER_ADMIN"}:
            raise ValueError("Vai trò tài khoản không hợp lệ.")
        if table == "admin" and any(record.get(key) is not None for key in ("reset_token", "expire_at")):
            raise PermissionError("Không được thay đổi mã đặt lại mật khẩu qua đồng bộ.")
        model = models[table]
        item = {**record, **({"uuid": row_uuid} if row_uuid else {})}
        existing = SyncRepository._find_existing(table, model, item)
        if table == "admin" and "has_iris" in record:
            current_iris = (existing.has_iris or 0) if existing is not None else 0
            if record["has_iris"] != current_iris:
                raise PermissionError("Trạng thái Iris cần được xác nhận bởi dịch vụ SDK, không qua đồng bộ hồ sơ.")
        if existing is not None and any(record.get(key) is not None and
                record[key] != getattr(existing, key) for key in keys[table]):
            raise PermissionError("Không được thay đổi mã định danh của bản ghi.")
        if actor.role != "SUPER_ADMIN":
            if table == "admin":
                if (operation == "DELETE" or record.get("admin_id") != actor.admin_id
                        or record.get("role", actor.role) != actor.role
                        or record.get("deleted_at") is not None
                        or (existing is not None and existing.admin_id != actor.admin_id)):
                    raise PermissionError("Admin chỉ được đồng bộ hồ sơ của chính mình.")
            elif table == "subjects":
                if ((existing is not None and existing.instructor_id != actor.admin_id)
                        or operation != "DELETE" and record.get("instructor_id") != actor.admin_id):
                    raise PermissionError("Admin chỉ được sửa môn mình phụ trách.")
            elif table == "students":
                if operation == "DELETE" or record.get("deleted_at") is not None:
                    raise PermissionError("Chỉ Super Admin được xóa hồ sơ sinh viên.")
                if existing is not None and existing.deleted_at is not None:
                    raise PermissionError("Hồ sơ sinh viên đã bị vô hiệu hóa.")
                student_id = record.get("student_id") or getattr(existing, "student_id", None)
                enrolled = Enrollment.query.filter(Enrollment.student_id == student_id,
                    Enrollment.subject_id.in_(assigned), Enrollment.deleted_at.is_(None)).first()
                new_in_scope = existing is None and any(sid == student_id and sub in assigned
                                                      for sid, sub in pending_memberships)
                if not student_id or not (enrolled or new_in_scope):
                    raise PermissionError("Sinh viên không thuộc môn được phân công.")
            else:
                subject_id = record.get("subject_id") or getattr(existing, "subject_id", None)
                if subject_id not in assigned or existing is not None and existing.subject_id not in assigned:
                    raise PermissionError("Bản ghi ngoài môn được phân công.")
        if table == "checkin_history" and operation != "DELETE":
            student_id = record.get("student_id") or getattr(existing, "student_id", None)
            subject_id = record.get("subject_id") or getattr(existing, "subject_id", None)
            student = Student.query.filter_by(student_id=student_id).first()
            if student is not None and student.deleted_at is not None and existing is None:
                raise PermissionError("Không được điểm danh sinh viên đã bị vô hiệu hóa.")
            enrolled = Enrollment.query.filter_by(student_id=student_id, subject_id=subject_id,
                                                  deleted_at=None).first()
            if not enrolled and (student_id, subject_id) not in pending_memberships:
                raise PermissionError("Sinh viên chưa được ghi danh vào môn học.")


def guard_admin_lifecycle(admin, item, deleted_at):
    """Serialize the last-super-admin invariant across processes and whole batches."""
    import sqlalchemy as sa
    from app import db
    db.session.execute(sa.text("SELECT pg_advisory_xact_lock(78112601)"))
    next_role = item.get("role", getattr(admin, "role", None) or "ADMIN")
    if next_role not in {"ADMIN", "SUPER_ADMIN"}:
        raise ValueError("Vai trò tài khoản không hợp lệ.")
    if (getattr(admin, "role", None) == "SUPER_ADMIN" and admin.deleted_at is None
            and getattr(admin, "is_active", True)):
        if deleted_at is not None or next_role != "SUPER_ADMIN":
            with db.session.no_autoflush:
                remaining = Admin.query.filter_by(role="SUPER_ADMIN", deleted_at=None, is_active=True).count()
            if remaining <= 1:
                raise PermissionError("Không được xóa hoặc hạ quyền Super Admin cuối cùng.")
