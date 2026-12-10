from datetime import timedelta
from uuid import uuid4
import math
import sqlalchemy as sa
from sqlalchemy.exc import IntegrityError, DataError
from app import db
from app.models import (
    Admin,
    Subject,
    Student,
    Enrollment,
    CheckinHistory,
    EmailRecipient,
    AuditEvent,
)
from app.repositories.base_repository import BaseRepository
from app.csv_validation import valid_contact, valid_time_slot
from app.auth import hash_password, is_sync_checkin_hash
from app.student_photos import decode_photo

# Thứ tự bảng từ cha -> con để đảm bảo khóa ngoại khi đồng bộ
SYNC_TABLES = [
    ("admin", Admin),
    ("subjects", Subject),
    ("students", Student),
    ("enrollments", Enrollment),
    ("checkin_history", CheckinHistory),
    ("email_recipients", EmailRecipient),
]

TABLE_NAME_ALIASES = {
    "admin": ("admin", Admin),
    "admins": ("admin", Admin),
    "subject": ("subjects", Subject),
    "subjects": ("subjects", Subject),
    "student": ("students", Student),
    "students": ("students", Student),
    "enrollment": ("enrollments", Enrollment),
    "enrollments": ("enrollments", Enrollment),
    "checkin_history": ("checkin_history", CheckinHistory),
    "email_recipient": ("email_recipients", EmailRecipient),
    "email_recipients": ("email_recipients", EmailRecipient),
}

TABLE_PRIORITY = {name: idx for idx, (name, _) in enumerate(SYNC_TABLES)}


def _record_sync_audit(request_id, actor, table_name, target, action):
    # Store identifiers only, never sync payloads (profiles, credentials, biometrics).
    db.session.add(AuditEvent(request_id=request_id, actor_type="ADMIN",
        actor_id=actor.admin_id, action="SYNC_" + action,
        target_type=table_name.upper(), target_id=target.uuid, result="SUCCESS"))


def _hash_password_if_needed(raw_password: str) -> str:
    if not raw_password:
        raise ValueError("Mật khẩu admin không được để trống.")
    if raw_password.startswith("pbkdf2_sha256$"):
        return raw_password
    # Nếu đã là chuỗi SHA-256 hex (64 ký tự hex) thì giữ nguyên
    if len(raw_password) == 64 and all(c in "0123456789abcdefABCDEF" for c in raw_password):
        return raw_password.lower()
    return hash_password(raw_password)


def _validate_embedding(emb):
    if emb is None:
        return None
    if not isinstance(emb, (list, tuple)) or len(emb) != 192:
        raise ValueError("Trường face_embedding phải là mảng số thực có đúng 192 chiều.")
    try:
        if any(isinstance(x, bool) or not isinstance(x, (int, float)) for x in emb):
            raise ValueError("Vector phải chứa số.")
        values = [float(x) for x in emb]
        if not all(math.isfinite(x) and abs(x) <= 3.402823466e38 for x in values) or not any(values):
            raise ValueError("Vector phải hữu hạn và khác vector 0.")
        return values
    except (TypeError, ValueError) as exc:
        raise ValueError("Trường face_embedding chứa giá trị không phải số.") from exc


class SyncRepository(BaseRepository):
    @staticmethod
    def scoped_query(model_class, admin_id=None):
        query = model_class.query
        if admin_id is None:
            return query

        assigned_subjects = sa.select(Subject.subject_id).where(
            Subject.instructor_id == admin_id,
            Subject.deleted_at.is_(None),
        )
        if model_class is Admin:
            return query.filter(Admin.admin_id == admin_id)
        if model_class is Subject:
            return query.filter(Subject.instructor_id == admin_id)
        if model_class is Student:
            enrolled_students = sa.select(Enrollment.student_id).where(
                Enrollment.subject_id.in_(assigned_subjects),
                Enrollment.deleted_at.is_(None),
            )
            return query.filter(Student.student_id.in_(enrolled_students))
        return query.filter(model_class.subject_id.in_(assigned_subjects))

    @staticmethod
    def pull_changes_by_seq(model_class, after_seq: int, limit: int = 100):
        """
        Lấy danh sách bản ghi thay đổi của một bảng dựa vào cột seq lớn hơn after_seq.
        Bao gồm cả bản ghi đã xóa mềm (deleted_at != None).
        """
        return (
            model_class.query
            .filter(model_class.seq > after_seq)
            .order_by(model_class.seq.asc())
            .limit(limit)
            .all()
        )

    @staticmethod
    def get_latest_seq(admin_id=None) -> int:
        max_seqs = []
        for _, model_cls in SYNC_TABLES:
            val = SyncRepository.scoped_query(model_cls, admin_id).with_entities(
                sa.func.max(model_cls.seq)
            ).scalar()
            if val is not None:
                max_seqs.append(int(val))
        return max(max_seqs) if max_seqs else 0

    @staticmethod
    def pull_all_changes(after_seq: int = 0, limit: int = 100,
                         flat_changes: bool = False, admin_id=None) -> dict:
        """
        Lấy thay đổi trên toàn bộ 6 bảng có seq > after_seq, phân trang theo global seq.
        - Khi flat_changes=False (mặc định khi gọi qua after_seq): trả về changes gom nhóm theo tên bảng.
        - Khi flat_changes=True (khi Android SyncManager gọi qua since_seq): trả về changes dạng danh sách SyncChange
          kèm new_seq, has_more tương thích 100% với SyncPullResponse.java.
        """
        limit = max(1, min(int(limit), 500))
        after_seq = max(0, int(after_seq))

        # Thu thập các cặp (seq, table_name, record) có seq > after_seq
        candidates = []
        for table_name, model_cls in SYNC_TABLES:
            rows = (
                SyncRepository.scoped_query(model_cls, admin_id)
                .filter(model_cls.seq > after_seq)
                .order_by(model_cls.seq.asc())
                .limit(limit + 1)
                .all()
            )
            for row in rows:
                candidates.append((int(row.seq), table_name, row))

        candidates.sort(key=lambda item: item[0])
        has_more = len(candidates) > limit
        selected = candidates[:limit]

        next_seq = selected[-1][0] if selected else after_seq
        latest_seq = SyncRepository.get_latest_seq(admin_id)

        def sync_payload(table_name, row):
            data = row.to_dict(include_checkin_password=True, include_face_embedding=True, include_photo=True) if table_name == "students" else row.to_dict()
            if table_name == "enrollments" and row.deleted_at is None:
                student = Student.query.filter_by(student_id=row.student_id, deleted_at=None).first()
                if student is not None:
                    data["student"] = student.to_dict(include_checkin_password=True, include_face_embedding=True, include_photo=True)
            return data

        if flat_changes:
            change_list = []
            for seq_val, table_name, row in selected:
                op = "DELETE" if row.deleted_at is not None else "INSERT"
                change_list.append(
                    {
                        "change_id": row.uuid,
                        "uuid": row.uuid,
                        "table_name": table_name,
                        "operation": op,
                        "payload": sync_payload(table_name, row),
                        "updated_at": BaseRepository.to_epoch_ms(row.updated_at),
                        "seq": seq_val,
                    }
                )
            return {
                "new_seq": next_seq,
                "after_seq": after_seq,
                "next_seq": next_seq,
                "latest_seq": latest_seq,
                "limit": limit,
                "has_more": has_more,
                "changes": change_list,
            }

        changes = {table_name: [] for table_name, _ in SYNC_TABLES}
        for _, table_name, row in selected:
            changes[table_name].append(sync_payload(table_name, row))

        return {
            "after_seq": after_seq,
            "next_seq": next_seq,
            "new_seq": next_seq,
            "latest_seq": latest_seq,
            "limit": limit,
            "has_more": has_more,
            "changes": changes,
        }

    @staticmethod
    def _find_existing(table_name: str, model_cls, item: dict):
        if table_name == "checkin_history" and all(item.get(key) for key in
                ("student_id", "subject_id", "checkin_date")):
            # Legacy clients support one checkin per subject/day. Serialize this
            # key until explicit session IDs replace the legacy daily contract.
            identity = repr((item["student_id"], item["subject_id"], item["checkin_date"]))
            db.session.execute(sa.text("SELECT pg_advisory_xact_lock(hashtextextended(:identity,0))"),
                               {"identity": identity})
        if table_name == "students":
            # Serialize recovery decisions with concurrent avatar edits/removals.
            query = Student.query.populate_existing().with_for_update()
            if item.get("uuid"):
                found = query.filter_by(uuid=item["uuid"]).first()
                if found is not None:
                    return found
            if item.get("student_id"):
                return query.filter_by(student_id=item["student_id"]).first()
            return None
        rec_uuid = item.get("uuid")
        if rec_uuid:
            found = model_cls.query.filter_by(uuid=rec_uuid).first()
            if found:
                return found

        if table_name == "admin":
            if item.get("admin_id"):
                found = Admin.query.filter_by(admin_id=item["admin_id"]).first()
                if found:
                    return found
            if item.get("email"):
                return Admin.query.filter_by(email=item["email"]).first()

        elif table_name == "subjects":
            if item.get("subject_id"):
                return Subject.query.filter_by(subject_id=item["subject_id"]).first()

        elif table_name == "students":
            if item.get("student_id"):
                return Student.query.filter_by(student_id=item["student_id"]).first()

        elif table_name == "enrollments":
            if item.get("student_id") and item.get("subject_id"):
                return Enrollment.query.filter_by(
                    student_id=item["student_id"],
                    subject_id=item["subject_id"],
                ).first()

        elif table_name == "checkin_history":
            if all(item.get(key) for key in ("student_id", "subject_id", "checkin_date")):
                return CheckinHistory.query.filter_by(student_id=item["student_id"],
                    subject_id=item["subject_id"], checkin_date=item["checkin_date"], deleted_at=None).first()

        elif table_name == "email_recipients":
            if item.get("subject_id") and item.get("email_address"):
                found = EmailRecipient.query.filter_by(
                    subject_id=item["subject_id"],
                    email_address=item["email_address"],
                ).first()
                if found:
                    return found

        return None

    @staticmethod
    def _push_outbox_change_list(changes_list: list, actor, request_id) -> dict:
        """
        Xử lý danh sách SyncChange từ Android SyncPushRequest:
        [{"change_id", "uuid", "table_name", "operation": "INSERT"|"UPDATE"|"DELETE", "payload": {...}, "updated_at"}]
        Hỗ trợ partial success bằng SAVEPOINT (begin_nested) cho từng bản ghi.
        """
        applied_counts = {t: 0 for t, _ in SYNC_TABLES}
        skipped_counts = {t: 0 for t, _ in SYNC_TABLES}
        synced_change_ids = []
        failed_change_ids = []
        synced_uuids = []
        failed_uuids = []
        errors = []

        # Sắp xếp theo thứ tự bảng cha -> con để hạn chế lỗi khóa ngoại khi cùng lô
        indexed_changes = list(enumerate(changes_list))

        def _sort_key(pair):
            idx, chg = pair
            if not isinstance(chg, dict):
                return (999, idx)
            raw_tbl = str(chg.get("table_name") or "").strip().lower()
            canonical_tbl = TABLE_NAME_ALIASES.get(raw_tbl, (raw_tbl, None))[0]
            op = str(chg.get("operation") or "").strip().upper()
            # Nếu là DELETE thì xóa bảng con trước, nếu INSERT/UPDATE thì bảng cha trước
            priority = TABLE_PRIORITY.get(canonical_tbl, 99)
            if op == "DELETE":
                priority = 100 - priority
            return (priority, idx)

        indexed_changes.sort(key=_sort_key)

        # Memberships and their dependent profiles/attendance form one unit. A
        # rejected row must never leave its dependents committed or acknowledged.
        batch = db.session.begin_nested()

        for _, change in indexed_changes:
            if not isinstance(change, dict):
                raise ValueError("Mỗi phần tử trong 'changes' phải là một JSON object.")

            change_id = change.get("change_id") or change.get("uuid")
            rec_uuid = change.get("uuid") or change_id
            raw_table = str(change.get("table_name") or "").strip().lower()
            operation = str(change.get("operation") or "UPSERT").strip().upper()
            inner_payload = change.get("payload") if isinstance(change.get("payload"), dict) else {}

            if raw_table not in TABLE_NAME_ALIASES:
                err_msg = f"Bảng '{raw_table}' không hợp lệ."
                errors.append(err_msg)
                if change_id:
                    failed_change_ids.append(str(change_id))
                if rec_uuid:
                    failed_uuids.append(str(rec_uuid))
                continue

            table_name, model_cls = TABLE_NAME_ALIASES[raw_table]
            merged_item = dict(inner_payload)
            if rec_uuid:
                merged_item["uuid"] = str(rec_uuid)
            if change.get("updated_at") is not None:
                merged_item["updated_at"] = change.get("updated_at")
            if operation == "INSERT":
                # Android physically recreates enrollments with a new UUID and
                # omits deleted_at. Revive the matched natural-key row.
                merged_item.setdefault("deleted_at", None)

            now = BaseRepository.get_current_time()
            incoming_updated_at = BaseRepository.parse_datetime(merged_item.get("updated_at")) or now
            versioned_student = table_name == "students" and "expected_seq" in change
            if versioned_student:
                incoming_updated_at = now
            if operation == "DELETE":
                incoming_deleted_at = BaseRepository.parse_datetime(merged_item.get("deleted_at")) or incoming_updated_at
                merged_item["deleted_at"] = incoming_deleted_at
            else:
                incoming_deleted_at = BaseRepository.parse_datetime(merged_item.get("deleted_at"))

            try:
                with db.session.begin_nested():
                    if "face_embedding" in merged_item and merged_item["face_embedding"] is not None:
                        merged_item["face_embedding"] = _validate_embedding(merged_item["face_embedding"])

                    existing = SyncRepository._find_existing(table_name, model_cls, merged_item)

                    if existing is not None:
                        if table_name == "checkin_history" and existing.uuid != rec_uuid and operation != "DELETE":
                            skipped_counts[table_name] += 1
                        elif (
                            incoming_updated_at is not None
                            and existing.updated_at is not None
                            and incoming_updated_at < existing.updated_at and not versioned_student
                        ):
                            skipped_counts[table_name] += 1
                        else:
                            if operation == "DELETE":
                                if table_name == "admin":
                                    from app.authorization import guard_admin_lifecycle
                                    guard_admin_lifecycle(existing, merged_item, incoming_deleted_at)
                                    SyncRepository._revoke_admin_on_delete_transition(existing, incoming_deleted_at)
                                existing.deleted_at = incoming_deleted_at
                                existing.updated_at = incoming_updated_at
                            else:
                                SyncRepository._apply_fields(
                                    table_name,
                                    existing,
                                    merged_item,
                                    incoming_updated_at=incoming_updated_at,
                                    incoming_deleted_at=incoming_deleted_at,
                                    is_new=False,
                                )
                            applied_counts[table_name] += 1
                            _record_sync_audit(request_id, actor, table_name, existing,
                                               "DELETE" if operation == "DELETE" else "UPDATE")
                            if versioned_student:
                                existing.seq = db.session.execute(sa.select(sa.func.nextval("global_sync_seq"))).scalar_one()
                    else:
                        if operation == "DELETE":
                            # Bản ghi cần xóa chưa từng tồn tại trên Server -> coi như đã xử lý xong
                            skipped_counts[table_name] += 1
                        else:
                            new_obj = model_cls()
                            SyncRepository._apply_fields(
                                table_name,
                                new_obj,
                                merged_item,
                                incoming_updated_at=incoming_updated_at,
                                incoming_deleted_at=incoming_deleted_at,
                                is_new=True,
                            )
                            db.session.add(new_obj)
                            applied_counts[table_name] += 1
                            _record_sync_audit(request_id, actor, table_name, new_obj, "CREATE")

                    db.session.flush()

                if change_id:
                    synced_change_ids.append(str(change_id))
                if rec_uuid:
                    synced_uuids.append(str(rec_uuid))

            except (IntegrityError, DataError, ValueError) as exc:
                # Driver messages may contain SQL parameters, credentials or
                # biometric payloads. Only our semantic validation is public.
                errors.append(str(exc) if isinstance(exc, ValueError) else
                              "Dữ liệu không đáp ứng kiểu, giới hạn hoặc ràng buộc cơ sở dữ liệu.")
                if change_id:
                    failed_change_ids.append(str(change_id))
                if rec_uuid:
                    failed_uuids.append(str(rec_uuid))

        if errors:
            batch.rollback()
            applied_counts = {t: 0 for t, _ in SYNC_TABLES}
            skipped_counts = {t: 0 for t, _ in SYNC_TABLES}
            synced_change_ids = []
            synced_uuids = []
            failed_change_ids = [str(row.get('change_id') or row.get('uuid'))
                                 for row in changes_list if row.get('change_id') or row.get('uuid')]
            failed_uuids = [str(row.get('uuid') or row.get('change_id'))
                            for row in changes_list if row.get('uuid') or row.get('change_id')]
        else:
            batch.commit()
        db.session.commit()
        latest_seq = SyncRepository.get_latest_seq()

        return {
            "status": "ok",
            "success": len(failed_change_ids) == 0 or len(synced_change_ids) > 0,
            "synced_change_ids": synced_change_ids,
            "student_versions": {row.uuid: int(row.seq) for row in Student.query.filter(Student.uuid.in_(synced_uuids)).all()},
            "failed_change_ids": failed_change_ids,
            "synced_uuids": synced_uuids,
            "failed_uuids": failed_uuids,
            "error_message": "; ".join(errors) if errors else None,
            "applied": applied_counts,
            "skipped": skipped_counts,
            "latest_seq": latest_seq,
        }

    @staticmethod
    def push_changes(payload: dict, actor=None) -> dict:
        """
        Xử lý đẩy dữ liệu (Upsert + Soft Delete) cho 6 bảng theo thứ tự cha -> con.
        Chiến lược xung đột: Last-Write-Wins (LWW) dựa trên updated_at.
        Hỗ trợ đồng thời 2 định dạng:
        1. Định dạng Outbox List từ Android SyncManager: {"device_id": ..., "changes": [{"uuid", "table_name", "operation", "payload", "updated_at"}]}
        2. Định dạng Object gom theo bảng: {"students": [...], "subjects": [...]} (hoặc {"changes": {"students": [...]}})
        """
        from app.authorization import canonical_sync_payload, authorize_sync_push
        payload = canonical_sync_payload(payload)
        authorize_sync_push(payload, actor)
        request_id = str(uuid4())
        if isinstance(payload.get("changes"), list):
            # New clients pin Student edits to the exact server snapshot they
            # edited. Legacy clients retain their historical timestamp contract.
            conflicts = []
            for change in payload["changes"]:
                if change["table_name"] != "students" or "expected_seq" not in change:
                    continue
                expected = change["expected_seq"]
                if type(expected) is not int or expected < -1:
                    raise ValueError("Invalid expected Student sequence.")
                item = {**change.get("payload", {}), "uuid": change.get("uuid")}
                current = SyncRepository._find_existing("students", Student, item)
                actual = int(current.seq) if current is not None else 0
                if expected != actual:
                    conflicts.append({"change_id": str(change.get("change_id")),
                                      "uuid": change.get("uuid"), "current_seq": actual})
            if conflicts:
                db.session.rollback()
                return {"success": False, "synced_change_ids": [], "synced_uuids": [],
                        "failed_change_ids": [str(c.get("change_id") or c.get("uuid")) for c in payload["changes"]],
                        "conflicts": conflicts, "error_message": "VERSION_CONFLICT: review Student edits in Sync Center."}
            # A matched revision supersedes wall-clock LWW for opted-in rows.
            # Use server time rather than a potentially skewed phone clock.
            for change in payload["changes"]:
                if change["table_name"] == "students" and "expected_seq" in change:
                    change["updated_at"] = BaseRepository.to_epoch_ms(BaseRepository.get_current_time())
        if not isinstance(payload, dict):
            raise ValueError("Body JSON phải là một object.")

        if isinstance(payload.get("changes"), list):
            for change in payload["changes"]:
                if (not isinstance(change, dict)
                        or not change.get("table_name")
                        or (str(change.get("operation") or "").upper() != "DELETE"
                            and not isinstance(change.get("payload"), dict))):
                    raise ValueError("Mỗi thay đổi cần table_name và payload dạng JSON object, trừ DELETE.")
            return SyncRepository._push_outbox_change_list(payload["changes"], actor, request_id)

        changes_root = payload.get("changes") if isinstance(payload.get("changes"), dict) else payload

        applied_counts = {t: 0 for t, _ in SYNC_TABLES}
        skipped_counts = {t: 0 for t, _ in SYNC_TABLES}
        synced_uuids = []

        for table_name, model_cls in SYNC_TABLES:
            records = changes_root.get(table_name, [])
            if records is None:
                continue
            if not isinstance(records, list):
                raise ValueError(f"Trường '{table_name}' phải là một danh sách (array).")

            for item in records:
                if not isinstance(item, dict):
                    raise ValueError(f"Bản ghi trong '{table_name}' phải là một object JSON.")

                incoming_updated_at = BaseRepository.parse_datetime(item.get("updated_at"))
                incoming_deleted_at = BaseRepository.parse_datetime(item.get("deleted_at"))
                if "face_embedding" in item and item["face_embedding"] is not None:
                    item = dict(item)
                    item["face_embedding"] = _validate_embedding(item["face_embedding"])

                existing = SyncRepository._find_existing(table_name, model_cls, item)

                if existing is not None:
                    if (table_name == "checkin_history" and item.get("uuid")
                            and existing.uuid != item["uuid"] and incoming_deleted_at is None):
                        skipped_counts[table_name] += 1
                        synced_uuids.append(item["uuid"])
                        continue
                    # Last-Write-Wins: UUID của thiết bị khác không được bỏ qua thời gian cập nhật.
                    if (
                        incoming_updated_at is not None
                        and existing.updated_at is not None
                        and incoming_updated_at < existing.updated_at
                    ):
                        skipped_counts[table_name] += 1
                        if getattr(existing, "uuid", None):
                            synced_uuids.append(existing.uuid)
                        continue

                    if (
                        incoming_updated_at is not None
                        and existing.updated_at is not None
                        and incoming_updated_at == existing.updated_at
                    ):
                        # Tránh trigger bump_sync_metadata hiểu nhầm NEW.updated_at = OLD.updated_at rồi ghi đè thành CURRENT_TIMESTAMP
                        incoming_updated_at = incoming_updated_at + timedelta(microseconds=1)

                    SyncRepository._apply_fields(
                        table_name,
                        existing,
                        item,
                        incoming_updated_at=incoming_updated_at,
                        incoming_deleted_at=incoming_deleted_at,
                        is_new=False,
                    )
                    target_obj = existing
                    audit_action = "DELETE" if incoming_deleted_at is not None else "UPDATE"
                else:
                    new_obj = model_cls()
                    SyncRepository._apply_fields(
                        table_name,
                        new_obj,
                        item,
                        incoming_updated_at=incoming_updated_at,
                        incoming_deleted_at=incoming_deleted_at,
                        is_new=True,
                    )
                    db.session.add(new_obj)
                    target_obj = new_obj
                    audit_action = "CREATE"

                _record_sync_audit(request_id, actor, table_name, target_obj, audit_action)
                db.session.flush()
                applied_counts[table_name] += 1
                if getattr(target_obj, "uuid", None):
                    synced_uuids.append(target_obj.uuid)

        db.session.commit()
        latest_seq = SyncRepository.get_latest_seq()

        return {
            "status": "ok",
            "success": True,
            "synced_change_ids": synced_uuids,
            "failed_change_ids": [],
            "synced_uuids": synced_uuids,
            "failed_uuids": [],
            "error_message": None,
            "applied": applied_counts,
            "skipped": skipped_counts,
            "latest_seq": latest_seq,
        }

    @staticmethod
    def _revoke_admin_on_delete_transition(admin, deleted_at):
        """Restoring a soft-deleted account must require fresh credentials."""
        if (admin.deleted_at is None) != (deleted_at is None):
            admin.auth_version = (admin.auth_version or 0) + 1
            admin.reset_token = None
            admin.expire_at = None

    @staticmethod
    def _apply_fields(
        table_name: str,
        obj,
        item: dict,
        incoming_updated_at=None,
        incoming_deleted_at=None,
        is_new: bool = False,
    ):
        if table_name == "subjects" and incoming_deleted_at is None:
            previous_instructor = getattr(obj, "instructor_id", None)
            instructor_id = item.get("instructor_id", previous_instructor)
            if instructor_id is not None and (is_new or instructor_id != previous_instructor):
                instructor = db.session.get(Admin, instructor_id)
                if (instructor is None or not instructor.is_active
                        or instructor.deleted_at is not None
                        or instructor.role not in {"ADMIN", "SUPER_ADMIN"}):
                    raise ValueError("Assigned instructor must be an active staff account.")
        if table_name == "admin":
            from app.authorization import guard_admin_lifecycle
            guard_admin_lifecycle(obj, item, incoming_deleted_at)
            if not is_new and "deleted_at" in item:
                SyncRepository._revoke_admin_on_delete_transition(obj, incoming_deleted_at)
        if table_name == "students" and item.get("media_backfill") is True:
            if is_new:
                raise ValueError("Media recovery requires an existing student.")
            if getattr(obj, "deleted_at", None) is not None:
                return
            # Recovery only fills media still missing when the locked row is read.
            # Ignore stale profile fields and never undo an intentional removal.
            media = {}
            if obj.face_embedding is None and item.get("face_embedding") is not None:
                media["face_embedding"] = item["face_embedding"]
            if obj.photo_data is None and not obj.photo_deleted and item.get("photo_base64") is not None:
                media["photo_base64"] = item["photo_base64"]
                media["photo_sha256"] = item.get("photo_sha256")
            if not media:
                return
            item = media
        now = BaseRepository.get_current_time()
        if is_new or not getattr(obj, "uuid", None):
            obj.uuid = item.get("uuid") or BaseRepository.generate_uuid()

        obj.updated_at = incoming_updated_at or now
        if "deleted_at" in item:
            obj.deleted_at = incoming_deleted_at
        elif is_new:
            obj.deleted_at = None

        if table_name == "admin":
            admin_id = item.get("admin_id") or getattr(obj, "admin_id", None)
            email = item.get("email") or getattr(obj, "email", None)
            full_name = item.get("full_name") or getattr(obj, "full_name", None)
            if not admin_id or not email or not full_name:
                raise ValueError("Bảng 'admin' yêu cầu bắt buộc: admin_id, email, full_name.")
            if not valid_contact({"email": str(email), "phone": item.get("phone", getattr(obj, "phone", "")) or ""}):
                raise ValueError("Email hoặc số điện thoại giảng viên không hợp lệ.")
            admin_code = item.get("admin_code", getattr(obj, "admin_code", None))
            if admin_code:
                duplicate = Admin.query.filter_by(admin_code=admin_code).first()
                if duplicate is not None and duplicate.admin_id != str(admin_id):
                    raise ValueError("Mã giảng viên đã tồn tại.")
            obj.admin_id = str(admin_id)
            obj.email = str(email)
            obj.full_name = str(full_name)
            if "password" in item and item["password"]:
                obj.password = _hash_password_if_needed(str(item["password"]))
            elif is_new and not getattr(obj, "password", None):
                raise ValueError("Admin mới cần mật khẩu; không dùng mật khẩu mặc định.")
            for field in (
                "date_of_birth",
                "phone",
                "gender",
                "photo_path",
                "description",
                "role",
                "admin_code",
                "is_first_login",
                "has_iris",
                "face_embedding",
            ):
                if field in item:
                    setattr(obj, field, item[field])

        elif table_name == "subjects":
            subject_id = item.get("subject_id") or getattr(obj, "subject_id", None)
            subject_name = item.get("subject_name") or getattr(obj, "subject_name", None)
            if not subject_id or not subject_name:
                raise ValueError("Bảng 'subjects' yêu cầu bắt buộc: subject_id, subject_name.")
            if not valid_time_slot(item.get("time_slot", getattr(obj, "time_slot", None))):
                raise ValueError("Khung giờ môn học không hợp lệ.")
            obj.subject_id = str(subject_id)
            obj.subject_name = str(subject_name)
            for field in (
                "time_slot",
                "created_by",
                "instructor_id",
                "subject_status",
                "created_at",
                "semester_start_date",
                "semester_end_date",
            ):
                if field in item:
                    setattr(obj, field, item[field])

        elif table_name == "students":
            student_id = item.get("student_id") or getattr(obj, "student_id", None)
            if not student_id:
                raise ValueError("Bảng 'students' yêu cầu bắt buộc: student_id.")
            if not valid_contact({"email": item.get("email", getattr(obj, "email", "")) or "",
                                  "phone": item.get("phone", getattr(obj, "phone", "")) or ""}):
                raise ValueError("Email hoặc số điện thoại sinh viên không hợp lệ.")
            obj.student_id = str(student_id)
            if "photo_base64" in item or "photo_sha256" in item:
                if "photo_base64" not in item or "photo_sha256" not in item:
                    raise ValueError("Ảnh sinh viên yêu cầu cả photo_base64 và photo_sha256.")
                if item["photo_base64"] is None and item["photo_sha256"] is None:
                    obj.photo_data = None
                    obj.photo_deleted = True
                else:
                    obj.photo_data = decode_photo(item["photo_base64"], item["photo_sha256"])
                    obj.photo_deleted = False
            for field in (
                "full_name",
                "email",
                "phone",
                "photo_path",
                "face_embedding",
            ):
                if field in item:
                    setattr(obj, field, item[field])
            if "checkin_password" in item:
                value = item["checkin_password"]
                if not is_sync_checkin_hash(value):
                    raise ValueError("Dữ liệu đồng bộ mật khẩu điểm danh phải là hash hợp lệ.")
                obj.checkin_password = value

        elif table_name == "enrollments":
            student_id = item.get("student_id") or getattr(obj, "student_id", None)
            subject_id = item.get("subject_id") or getattr(obj, "subject_id", None)
            if not student_id or not subject_id:
                raise ValueError("Bảng 'enrollments' yêu cầu bắt buộc: student_id, subject_id.")
            obj.student_id = str(student_id)
            obj.subject_id = str(subject_id)
            if "enrollment_status" in item:
                obj.enrollment_status = item["enrollment_status"]

        elif table_name == "checkin_history":
            student_id = item.get("student_id") or getattr(obj, "student_id", None)
            subject_id = item.get("subject_id") or getattr(obj, "subject_id", None)
            if not student_id or not subject_id:
                raise ValueError("Bảng 'checkin_history' yêu cầu bắt buộc: student_id, subject_id.")
            obj.student_id = str(student_id)
            obj.subject_id = str(subject_id)
            for field in ("checkin_time", "checkin_date"):
                if field in item:
                    setattr(obj, field, item[field])

        elif table_name == "email_recipients":
            subject_id = item.get("subject_id") or getattr(obj, "subject_id", None)
            email_address = item.get("email_address") or getattr(obj, "email_address", None)
            if not subject_id or not email_address:
                raise ValueError("Bảng 'email_recipients' yêu cầu bắt buộc: subject_id, email_address.")
            obj.subject_id = str(subject_id)
            obj.email_address = str(email_address)
            for field in ("recipient_name", "added_date", "is_selected"):
                if field in item:
                    setattr(obj, field, item[field])
