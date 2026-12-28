package com.iritech.irissample.database;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import androidx.annotation.WorkerThread;
import com.iritech.irissample.database.face.FaceDatabase;

/** Student data and embedding live in the SAME row in attendance.db. */
public final class StudentRepository {
    // Writers share the maintenance monitor; network sync uses a separate scheduler monitor.
    private final FaceDatabase database;
    public StudentRepository(FaceDatabase database) { this.database = database; }

    @WorkerThread public StudentEntity getById(String id) {
        return database.studentDao().getById(id);
    }

    // A withdrawn membership still owns the composite key. Reactivate it in place so
    // the student's retained history and the sync identity of the enrollment survive.
    private boolean activate(String studentId, String subjectId) {
        androidx.sqlite.db.SupportSQLiteDatabase sql = database.getOpenHelper().getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("enrollment_status", "Enrolled");
        if (sql.update("enrollments", SQLiteDatabase.CONFLICT_ABORT, values,
                "student_id=? AND subject_id=? AND enrollment_status IS NOT 'Enrolled'",
                new Object[]{studentId, subjectId}) > 0) return true;
        values.put("student_id", studentId);
        values.put("subject_id", subjectId);
        return sql.insert("enrollments", SQLiteDatabase.CONFLICT_IGNORE, values) != -1;
    }

    @WorkerThread public boolean enrollExisting(String studentId, String subjectId) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (subjectId == null || subjectId.trim().isEmpty()) return false;
            return database.runInTransaction(() -> {
                com.iritech.irissample.AccessPolicy.requireStudentWrite(database.context(),
                        database.getOpenHelper().getWritableDatabase(), studentId, subjectId, true);
                StudentEntity student = database.studentDao().getById(studentId);
                if (student == null || student.deletedAt != null)
                    throw new IllegalArgumentException("Sinh viên không tồn tại");
                com.iritech.irissample.ScheduleConflictGuard.enrollment(database.getOpenHelper().getWritableDatabase(), studentId, subjectId);
                boolean added = activate(studentId, subjectId);
                if (added) audit(com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_ENROLL,
                        studentId, subjectId);
                return added;
            });
        }
    }

    /** Called under FaceRepository's registration lock, after duplicate validation. */
    @WorkerThread public void save(StudentEntity input, String subjectId, boolean edit, boolean newPhoto) {
        saveInternal(input, subjectId, edit, newPhoto, false);
    }

    /** Untrusted form/CSV input: hash-shaped strings are also new passwords. */
    @WorkerThread public void saveWithPassword(StudentEntity input, String subjectId, boolean edit, boolean newPhoto) {
        saveInternal(input, subjectId, edit, newPhoto, true);
    }

    private void saveInternal(StudentEntity input, String subjectId, boolean edit, boolean newPhoto, boolean rawPassword) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            com.iritech.irissample.AccessPolicy.requireStudentWrite(database.context(),
                    database.getOpenHelper().getReadableDatabase(), input.studentId, subjectId, false);
            input.fullName = com.iritech.irissample.StudentNameNormalizer.normalize(input.fullName);
            com.iritech.irissample.StudentValidation.requireValid(input.studentId, input.fullName, input.email, input.phone);
            input.email = com.iritech.irissample.StudentValidation.trim(input.email);
            input.phone = com.iritech.irissample.StudentValidation.trim(input.phone);
            String supplied = input.checkinPassword;
            StudentEntity previous = database.studentDao().getById(input.studentId);
            boolean keep = previous != null && (supplied == null || supplied.isEmpty()
                    || (!rawPassword && java.util.Objects.equals(supplied, previous.checkinPassword)));
            if (!rawPassword && !keep && com.iritech.irissample.CheckinCredential.encoded(supplied))
                throw new IllegalStateException("Credential đã thay đổi; hãy tải lại sinh viên");
            String replacement = keep ? null : (supplied == null || supplied.isEmpty() ? ""
                    : com.iritech.irissample.CheckinCredential.hash(supplied));
            StudentEntity candidate = new StudentEntity(input.studentId, input.fullName, input.email, input.phone,
                    input.photoPath, input.checkinPassword, input.embedding);
            candidate.embedding512 = input.embedding512;
            candidate.uuid = input.uuid;
            candidate.updatedAt = input.updatedAt;
            candidate.deletedAt = input.deletedAt;
            database.runInTransaction(() -> {
                com.iritech.irissample.AccessPolicy.requireStudentWrite(database.context(),
                        database.getOpenHelper().getWritableDatabase(), input.studentId, subjectId, false);
                StudentDao dao = database.studentDao();
                StudentEntity old = dao.getById(input.studentId);
                if (old != null && old.deletedAt != null)
                    throw new IllegalStateException("Hồ sơ sinh viên đã bị vô hiệu hóa");
                if (edit && old == null) throw new IllegalStateException("Sinh viên không còn tồn tại");
                candidate.checkinPassword = keep && old != null ? old.checkinPassword : replacement;
                if ((newPhoto || old == null) && candidate.embedding != null) {
                    if (old != null && old.embedding != null
                            && !com.iritech.irissample.database.face.FaceSimilarityCalculator.isMatch(old.embedding, candidate.embedding))
                        throw new IllegalArgumentException("Khuôn mặt không khớp với sinh viên hiện tại");
                    if (com.iritech.irissample.database.face.FaceMatcher.findBestMatch(candidate.embedding,
                            dao.getFaceEmbeddings(), "students", input.studentId).isDuplicate())
                        throw new IllegalArgumentException("Khuôn mặt đã được đăng ký cho sinh viên khác");
                }
                boolean hadFace = old != null && old.embedding != null;
                boolean writesFace = old == null || newPhoto;
                if (old == null) {
                    dao.insert(candidate);
                } else {
                    StudentEntity saved = edit ? candidate : old;
                    saved.uuid = old.uuid;
                    saved.updatedAt = old.updatedAt;
                    if (newPhoto) {
                        saved.photoPath = input.photoPath;
                        saved.embedding = input.embedding;
                        saved.embedding512 = input.embedding512;
                    } else {
                        saved.photoPath = old.photoPath;
                        saved.embedding = old.embedding;
                        saved.embedding512 = old.embedding512;
                    }
                    if (dao.update(saved) != 1) throw new IllegalStateException("Không thể cập nhật sinh viên");
                }
                audit(old == null ? com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_CREATE
                        : com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_UPDATE,
                        input.studentId, subjectId);
                if (writesFace && input.embedding != null)
                    audit(com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_FACE_SAVE,
                            input.studentId, subjectId);
                else if (writesFace && hadFace)
                    audit(com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_FACE_DELETE,
                            input.studentId, subjectId);
                if (!edit && subjectId != null && !subjectId.trim().isEmpty()) {
                    com.iritech.irissample.ScheduleConflictGuard.enrollment(database.getOpenHelper().getWritableDatabase(), input.studentId, subjectId);
                    if (activate(input.studentId, subjectId))
                        audit(com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_ENROLL,
                                input.studentId, subjectId);
                }
            });
        }
    }

    private void audit(com.iritech.irissample.TransactionalOperationAudit.Action action,
                       String studentId, String subjectId) {
        com.iritech.irissample.TransactionalOperationAudit.record(database.context(),
                database.getOpenHelper().getWritableDatabase(), action, studentId, subjectId);
    }
}
