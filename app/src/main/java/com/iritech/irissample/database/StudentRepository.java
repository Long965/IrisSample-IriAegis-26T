package com.iritech.irissample.database;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import androidx.annotation.WorkerThread;
import com.iritech.irissample.database.face.FaceDatabase;

/** Student data and embedding live in the SAME row in attendance.db. */
public final class StudentRepository {
    private final FaceDatabase database;
    public StudentRepository(FaceDatabase database) { this.database = database; }

    @WorkerThread public StudentEntity getById(String id) {
        return database.studentDao().getById(id);
    }

    /** Called under FaceRepository's registration lock, after duplicate validation. */
    @WorkerThread public void save(StudentEntity input, String subjectId, boolean edit, boolean newPhoto) {
        database.runInTransaction(() -> {
            StudentDao dao = database.studentDao();
            StudentEntity old = dao.getById(input.studentId);
            if (edit && old == null) throw new IllegalStateException("Sinh viên không còn tồn tại");
            if (old == null) {
                dao.insert(input);
            } else {
                StudentEntity saved = edit ? input : old;
                saved.uuid = old.uuid;
                saved.updatedAt = old.updatedAt;
                if (newPhoto) {
                    saved.photoPath = input.photoPath;
                    saved.embedding = input.embedding;
                } else {
                    saved.photoPath = old.photoPath;
                    saved.embedding = old.embedding;
                }
                if (dao.update(saved) != 1) throw new IllegalStateException("Không thể cập nhật sinh viên");
            }
            if (!edit && subjectId != null && !subjectId.trim().isEmpty()) {
                ContentValues values = new ContentValues();
                values.put("student_id", input.studentId);
                values.put("subject_id", subjectId);
                values.put("enrollment_status", "Not Enrolled");
                // IGNORE only an already existing enrollment; FK/other errors still fail the transaction.
                database.getOpenHelper().getWritableDatabase().insert(
                        "enrollments", SQLiteDatabase.CONFLICT_IGNORE, values);
            }
        });
    }
}
