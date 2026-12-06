import csv
import io
from uuid import uuid4
from app import create_app, db
from app.models import Admin, Subject, Student, Enrollment, AuditEvent
from app.repositories.base_repository import BaseRepository
from app.auth import hash_password
from app.csv_validation import required_csv_columns, valid_contact, valid_time_slot


def resolve_csv_import_type(csv_content: str, import_type: str = None) -> str:
    """Use the same type detection before queueing and inside the worker."""
    selected = (import_type or "").strip().lower()
    if selected:
        return selected
    reader = csv.DictReader(io.StringIO(csv_content.strip()))
    headers = {h.strip().lower() for h in (reader.fieldnames or []) if h}
    if "subject_name" in headers:
        return "subjects"
    if "admin_id" in headers or "admin_code" in headers or (
        "email" in headers and ("role" in headers or "password" in headers)
        and "student_id" not in headers
    ):
        return "admin"
    return "students"


def process_csv_import(csv_content: str, import_type: str = None, default_subject_id: str = None,
                       actor_id: str = None, actor_stamp: str = None) -> dict:
    """
    Hàm xử lý import CSV chạy trên RQ Worker (hoặc trực tiếp).
    Hỗ trợ 3 loại dữ liệu:
    - students (mặc định): student_id, full_name, [phone, email, checkin_password, photo_path, subject_id, class_name]
    - subjects: subject_id, subject_name, [time_slot, created_by, instructor_id, subject_status, semester_start_date, semester_end_date]
    - admin: [admin_id], email, full_name, [password, phone, date_of_birth, gender, role, admin_code, description]
    """
    app = create_app()
    with app.app_context():
        from app.auth import valid_admin_session
        # Match sync's lock order before account imports can update another
        # principal or enforce the last-Super-Admin invariant.
        if resolve_csv_import_type(csv_content or '', import_type) in {'admin', 'admins'}:
            import sqlalchemy as sa
            db.session.execute(sa.text('SELECT pg_advisory_xact_lock(78112601)'))
        # Queue arguments carry the authenticated identity, never a client-supplied role.
        actor = Admin.query.filter_by(admin_id=actor_id).with_for_update().first() if actor_id else None
        if not valid_admin_session({"auth_stamp": actor_stamp, "sub": actor_id,
                                    "role": actor.role if actor else None,
                                    "principal_type": "admin"}, actor):
            raise PermissionError("Phiên nhập CSV đã hết hiệu lực. Vui lòng đăng nhập lại.")
        if not csv_content or not csv_content.strip():
            raise ValueError("Nội dung file CSV trống.")

        # Loại bỏ UTF-8 BOM nếu có
        if csv_content.startswith("\ufeff"):
            csv_content = csv_content.lstrip("\ufeff")

        reader = csv.DictReader(io.StringIO(csv_content.strip()))
        if not reader.fieldnames:
            raise ValueError("File CSV thiếu dòng tiêu đề (header).")

        resolved_type = resolve_csv_import_type(csv_content, import_type)
        required_csv_columns(resolved_type, reader.fieldnames)
        rows = list(reader)
        if actor.role != "SUPER_ADMIN":
            if resolved_type not in {"student", "students"}:
                raise PermissionError("Admin chỉ được nhập sinh viên vào môn phụ trách.")
            assigned = {subject.subject_id for subject in Subject.query.filter_by(
                instructor_id=actor.admin_id, deleted_at=None).with_for_update(read=True).all()}
            for raw in rows:
                normalized = {(key or "").strip().lower(): (value or "").strip()
                              for key, value in raw.items() if key is not None and isinstance(value, str)}
                if any(normalized.values()) and (normalized.get("subject_id") or default_subject_id) not in assigned:
                    raise PermissionError("Môn học không còn thuộc phạm vi phụ trách.")

        total_rows = 0
        imported = 0
        updated = 0
        skipped = 0
        errors = []
        request_id = str(uuid4())
        def record_import_action(action, target_type, target_id, result="SUCCESS"):
            db.session.add(AuditEvent(request_id=request_id, actor_type="ADMIN",
                actor_id=actor_id, action=action, target_type=target_type,
                target_id=target_id, result=result))

        now = BaseRepository.get_current_time()
        seen_student_ids = set()
        seen_admin_ids = set()
        seen_admin_emails = set()
        seen_admin_codes = set()

        for idx, raw_row in enumerate(rows, start=2):
            row = {
                (k.strip().lower() if k else ""): (v.strip() if isinstance(v, str) else "")
                for k, v in raw_row.items()
                if k is not None
            }
            if not any(row.values()):
                continue

            total_rows += 1
            counters = imported, updated, skipped
            try:
                with db.session.begin_nested():
                    if resolved_type in ("student", "students"):
                        student_id = row.get("student_id", "")
                        full_name = row.get("full_name", "")
                        if not student_id or not full_name:
                            skipped += 1
                            errors.append(f"Dòng {idx}: Thiếu student_id hoặc full_name.")
                            continue

                        subj_id = row.get("subject_id") or default_subject_id
                        if subj_id:
                            subject = Subject.query.filter_by(subject_id=subj_id, deleted_at=None).with_for_update(read=True).first()
                            if subject is None:
                                raise ValueError("Môn học không tồn tại")
                        existing = Student.query.filter_by(student_id=student_id).first()
                        if existing is not None and existing.deleted_at is None and subj_id and student_id not in seen_student_ids:
                            membership = Enrollment.query.filter_by(student_id=student_id, subject_id=subj_id).first()
                            if membership is None:
                                membership = Enrollment(student_id=student_id, subject_id=subj_id,
                                    enrollment_status="Not Enrolled", uuid=BaseRepository.generate_uuid(), updated_at=now)
                                db.session.add(membership)
                            else:
                                membership.deleted_at = None
                                membership.updated_at = now
                            record_import_action("CSV_ENROLL", "ENROLLMENTS", membership.uuid)
                            seen_student_ids.add(student_id)
                            updated += 1
                            continue
                        if not valid_contact(row) or student_id in seen_student_ids or existing is not None:
                            skipped += 1
                            errors.append(f"Dòng {idx}: Email, số điện thoại hoặc mã sinh viên không hợp lệ/trùng.")
                            continue
                        seen_student_ids.add(student_id)

                        student = Student(
                            student_id=student_id,
                            uuid=row.get("uuid") or BaseRepository.generate_uuid(),
                        )
                        db.session.add(student)

                        student.full_name = full_name
                        if row.get("email"):
                            student.email = row["email"]
                        if row.get("phone"):
                            student.phone = row["phone"]
                        if row.get("checkin_password"):
                            student.checkin_password = hash_password(row["checkin_password"])
                        if "photo_path" in row:
                            photo = row["photo_path"]
                            student.photo_path = None if (not photo or photo.upper() == "NULL") else photo

                        student.updated_at = now
                        student.deleted_at = None
                        record_import_action("CSV_CREATE", "STUDENTS", student.uuid)
                        db.session.flush()

                        # Nếu có subject_id trong dòng CSV hoặc truyền qua form-data thì tự động ghi danh vào enrollments
                        subj_id = row.get("subject_id") or default_subject_id
                        if subj_id:
                            enrollment = Enrollment.query.filter_by(
                                student_id=student_id,
                                subject_id=subj_id,
                            ).first()
                            if not enrollment:
                                enrollment = Enrollment(
                                    student_id=student_id,
                                    subject_id=subj_id,
                                    enrollment_status=row.get("enrollment_status") or "Not Enrolled",
                                    uuid=BaseRepository.generate_uuid(),
                                    updated_at=now,
                                )
                                db.session.add(enrollment)
                            else:
                                enrollment.deleted_at = None
                                enrollment.updated_at = now
                            record_import_action("CSV_ENROLL", "ENROLLMENTS", enrollment.uuid)

                        imported += 1

                    elif resolved_type in ("subject", "subjects"):
                        subject_id = row.get("subject_id") or row.get("subject_code", "")
                        subject_name = row.get("subject_name", "")
                        if not subject_id or not subject_name:
                            skipped += 1
                            errors.append(f"Dòng {idx}: Thiếu subject_id hoặc subject_name.")
                            continue
                        if not valid_time_slot(row.get("time_slot")):
                            skipped += 1
                            errors.append(f"Dòng {idx}: Khung giờ môn học không hợp lệ.")
                            continue

                        subject = Subject.query.filter_by(subject_id=subject_id).first()
                        is_new = subject is None
                        if is_new:
                            subject = Subject(
                                subject_id=subject_id,
                                uuid=row.get("uuid") or BaseRepository.generate_uuid(),
                            )
                            db.session.add(subject)

                        subject.subject_name = subject_name
                        for field in (
                            "time_slot",
                            "created_by",
                            "instructor_id",
                            "subject_status",
                            "created_at",
                            "semester_start_date",
                            "semester_end_date",
                        ):
                            if row.get(field):
                                setattr(subject, field, row[field])

                        subject.updated_at = now
                        subject.deleted_at = None
                        record_import_action("CSV_CREATE" if is_new else "CSV_UPDATE", "SUBJECTS", subject.uuid)
                        if is_new:
                            imported += 1
                        else:
                            updated += 1

                    elif resolved_type in ("admin", "admins", "lecturer", "lecturers"):
                        if row.get("role", "ADMIN") not in {"ADMIN", "SUPER_ADMIN"}:
                            raise ValueError("Vai trò không hợp lệ")
                        if not row.get("password"):
                            skipped += 1
                            errors.append(f"Dòng {idx}: Thiếu mật khẩu admin.")
                            continue
                        email = row.get("email", "")
                        full_name = row.get("full_name", "")
                        admin_id = row.get("admin_id") or (f"ADM_{email.split('@')[0]}" if email else "")
                        if not admin_id or not email or not full_name:
                            skipped += 1
                            errors.append(f"Dòng {idx}: Thiếu admin_id, email hoặc full_name.")
                            continue

                        admin_code = row.get("admin_code", "")
                        duplicate_code = admin_code and Admin.query.filter_by(admin_code=admin_code).first()
                        if (not valid_contact(row) or admin_id in seen_admin_ids or email in seen_admin_emails
                                or (admin_code and admin_code in seen_admin_codes) or duplicate_code
                                or Admin.query.filter((Admin.admin_id == admin_id) | (Admin.email == email)).first()):
                            skipped += 1
                            errors.append(f"Dòng {idx}: Email, số điện thoại hoặc mã giảng viên không hợp lệ/trùng.")
                            continue
                        seen_admin_ids.add(admin_id)
                        seen_admin_emails.add(email)
                        if admin_code:
                            seen_admin_codes.add(admin_code)

                        admin = Admin(
                            admin_id=admin_id,
                            email=email,
                            password=hash_password(row["password"]),
                            full_name=full_name,
                            uuid=row.get("uuid") or BaseRepository.generate_uuid(),
                        )
                        db.session.add(admin)

                        for field in (
                            "date_of_birth",
                            "phone",
                            "gender",
                            "photo_path",
                            "description",
                            "role",
                            "admin_code",
                        ):
                            if row.get(field):
                                setattr(admin, field, row[field])

                        admin.updated_at = now
                        admin.deleted_at = None
                        record_import_action("CSV_CREATE", "ADMIN", admin.uuid)
                        imported += 1
                    else:
                        raise ValueError(f"Loại import '{resolved_type}' không được hỗ trợ.")
                    db.session.flush()

            except Exception as row_exc:
                imported, updated, skipped = counters
                skipped += 1
                errors.append(f"Dòng {idx}: Không thể lưu bản ghi. Kiểm tra dữ liệu hoặc mã bị trùng.")

        target_type = ("STUDENTS" if resolved_type in ("student", "students") else
                       "SUBJECTS" if resolved_type in ("subject", "subjects") else "ADMIN")
        result = "SUCCESS" if not skipped else "PARTIAL" if imported + updated else "REJECTED"
        record_import_action("CSV_IMPORT", target_type, request_id, result)
        db.session.commit()
        return {
            "type": resolved_type,
            "total_rows": total_rows,
            "imported": imported,
            "updated": updated,
            "skipped": skipped,
            "errors": errors,
        }


