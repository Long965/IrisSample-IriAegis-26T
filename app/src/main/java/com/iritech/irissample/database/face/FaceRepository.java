package com.iritech.irissample.database.face;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import androidx.annotation.WorkerThread;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.iritech.irissample.FaceMatchHelper;
import com.iritech.irissample.FacePhotoFiles;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.StudentRepository;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/** One database and one registration lock for students and admin biometrics. */
public final class FaceRepository {
    private static final String TAG = "FaceRepository";
    private static volatile FaceRepository INSTANCE;
    private final Context context;
    private final FaceDatabase database;
    private final StudentRepository students;
    private final ReentrantLock registrationLock = new ReentrantLock();
    private boolean legacySynced;

    private FaceRepository(Context context) {
        this.context = context.getApplicationContext();
        database = FaceDatabase.getInstance(this.context);
        students = new StudentRepository(database);
    }

    public static FaceRepository getInstance(Context context) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (INSTANCE == null) {
                synchronized (FaceRepository.class) {
                    if (INSTANCE == null) INSTANCE = new FaceRepository(context);
                }
            }
            return INSTANCE;
        }
    }

    static void resetInstance() { INSTANCE = null; }
    public StudentRepository students() { return students; }

    private static void validateType(String type) {
        if (!"students".equals(type) && !"admins".equals(type)) {
            throw new IllegalArgumentException("Unknown face user type: " + type);
        }
    }

    /** Snapshot for repeated RAM matching/benchmarking. No JPG access or inference. */
    @WorkerThread public List<FaceEmbeddingEntity> getEmbeddings(String type) {
        if (type != null) validateType(type);
        List<FaceEmbeddingEntity> result = new ArrayList<>();
        if (type == null || "students".equals(type)) result.addAll(database.studentDao().getFaceEmbeddings());
        if (type == null || "admins".equals(type)) result.addAll(database.faceEmbeddingDao().getByUserType("admins"));
        return result;
    }

    /** Invalid input raises an error; it must never be interpreted as permission to register. */
    @WorkerThread public DuplicateCheckResult checkDuplicateFace(float[] embedding, String type, String excludeId) {
        registrationLock.lock();
        try {
            DuplicateCheckResult result =
                    FaceMatcher.findBestMatch(embedding, getEmbeddings(type), type, excludeId);
            if (result.isDuplicate() || !"admins".equals(type)
                    || embedding.length != Mbf512SimilarityCalculator.VECTOR_DIMENSION) return result;
            // A lecturer face must not belong to a student either, whoever was registered first.
            // excludeId is an admin ID, so it never excludes a student.
            DuplicateCheckResult student =
                    Mbf512FaceMatcher.findBestMatch(embedding, getMbf512Candidates(), null);
            return student.isDuplicate() ? DuplicateCheckResult.studentDuplicate(student.getMatchedEntityId(),
                    student.getMatchedName(), student.getSimilarity()) : result;
        } finally { registrationLock.unlock(); }
    }

    @WorkerThread public float[] getEmbedding(String id, String type) {
        validateType(type);
        if ("students".equals(type)) {
            StudentEntity student = students.getById(id);
            return student == null || student.deletedAt != null ? null : student.embedding;
        }
        FaceEmbeddingEntity face = database.faceEmbeddingDao().getByEntityId(id, type);
        return face == null ? null : FaceEmbeddingConverter.toFloatArray(face.getEmbeddingBlob());
    }

    /** Check + student/embedding + enrollment commit share a registration lock and Room transaction. */
    @WorkerThread public boolean insertStudentWithoutFace(StudentEntity student) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (student.studentId.trim().isEmpty()) throw new IllegalArgumentException("Mã sinh viên trống");
            if (student.embedding != null) throw new IllegalArgumentException("Use face registration to save an embedding");
            registrationLock.lock();
            try {
                boolean inserted = database.runInTransaction(() -> {
                    com.iritech.irissample.AccessPolicy.requireStudentWrite(context,
                            database.getOpenHelper().getWritableDatabase(), student.studentId, null, false);
                    if (students.getById(student.studentId) != null) return false;
                    students.saveWithPassword(student, null, false, false);
                    return true;
                });
                if (inserted && student.photoPath != null) legacySynced = false;
                return inserted;
            } finally { registrationLock.unlock(); }
        }
    }

    @WorkerThread public DuplicateCheckResult saveStudent(StudentEntity student, String subjectId,
                                                          boolean edit, boolean newPhoto) {
        return saveStudentInternal(student, subjectId, edit, newPhoto, false);
    }

    @WorkerThread public DuplicateCheckResult saveStudentWithPassword(StudentEntity student, String subjectId,
                                                                      boolean edit, boolean newPhoto) {
        return saveStudentInternal(student, subjectId, edit, newPhoto, true);
    }

    private DuplicateCheckResult saveStudentInternal(StudentEntity student, String subjectId,
                                                     boolean edit, boolean newPhoto, boolean rawPassword) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            registrationLock.lock();
            try {
                if (student.studentId.trim().isEmpty()) throw new IllegalArgumentException("Mã sinh viên trống");
                String[] originalPhoto = {null};
                DuplicateCheckResult result = database.runInTransaction(() -> {
                    com.iritech.irissample.AccessPolicy.requireStudentWrite(context,
                            database.getOpenHelper().getWritableDatabase(), student.studentId, subjectId, false);
                    StudentEntity original = students.getById(student.studentId);
                    originalPhoto[0] = original == null ? null : original.photoPath;
                    if (newPhoto || (students.getById(student.studentId) == null && (student.embedding != null || student.embedding512 != null))) {
                        if (student.embedding512 != null && !Mbf512SimilarityCalculator.isValidEmbedding(student.embedding512))
                            throw new IllegalArgumentException("Vector MBF 512D không hợp lệ");
                        if (student.embedding512 != null && original != null && original.deletedAt == null
                                && !Mbf512SimilarityCalculator.isValidEmbedding(original.embedding512)
                                && FaceSimilarityCalculator.isValidEmbedding(original.embedding)
                                && !FaceSimilarityCalculator.isValidEmbedding(student.embedding))
                            throw new IllegalArgumentException("Cần xác minh khuôn mặt với hồ sơ 192D cũ");
                        if (student.embedding != null) {
                            float[] previous = getEmbedding(student.studentId, "students");
                            if (FaceSimilarityCalculator.isValidEmbedding(previous) && !FaceSimilarityCalculator.isMatch(previous, student.embedding)) {
                                throw new IllegalArgumentException("Khuôn mặt không khớp với sinh viên hiện tại");
                            }
                            DuplicateCheckResult duplicate = checkDuplicateFace(student.embedding, "students", student.studentId);
                            if (duplicate.isDuplicate()) return duplicate;
                        }
                        if (student.embedding512 != null) {
                            float[] previous512 = getEmbedding512(student.studentId);
                            if (Mbf512SimilarityCalculator.isValidEmbedding(previous512) && !Mbf512SimilarityCalculator.isMatch(previous512, student.embedding512)) {
                                throw new IllegalArgumentException("Khuôn mặt không khớp với sinh viên hiện tại");
                            }
                            DuplicateCheckResult duplicate512 = checkDuplicateFaceMbf512(student.embedding512, student.studentId);
                            if (duplicate512.isDuplicate()) return duplicate512;
                        }
                    }
                    if (rawPassword) students.saveWithPassword(student, subjectId, edit, newPhoto);
                    else students.save(student, subjectId, edit, newPhoto);
                    return DuplicateCheckResult.noDuplicate();
                });
                if (!result.isDuplicate()) {
                    deleteUnreferencedPhoto(originalPhoto[0]);
                    if (student.embedding == null && student.embedding512 == null && student.photoPath != null) legacySynced = false;
                }
                return result;
            } finally { registrationLock.unlock(); }
        }
    }

    @WorkerThread public boolean saveFaceEmbedding(String id, String type, String name, String path, float[] embedding) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            validateType(type);
            byte[] blob = FaceEmbeddingConverter.fromFloatArray(embedding);
            if (id == null || id.trim().isEmpty() || blob == null) {
                throw new IllegalArgumentException("Invalid face identity or embedding");
            }
            registrationLock.lock();
            try {
                return database.runInTransaction(() -> {
                    com.iritech.irissample.AccessPolicy.requireFaceWrite(context,
                            database.getOpenHelper().getWritableDatabase(), id, type);
                    boolean saved = storeEmbedding(id, type, name, path, blob);
                    if (saved) auditFace(id, type, false);
                    return saved;
                });
            } finally { registrationLock.unlock(); }
        }
    }

    private boolean storeEmbedding(String id, String type, String name, String path, byte[] blob) {
        if ("students".equals(type)) {
            float[] vector = FaceEmbeddingConverter.toFloatArray(blob);
            if (vector.length != Mbf512SimilarityCalculator.VECTOR_DIMENSION) {
                return database.studentDao().updateEmbedding(id, blob) == 1;
            }
            // Ghi kèm dấu vân ảnh nguồn để đồng bộ biết vector 512D được tính từ ảnh nào.
            StudentEntity student = database.studentDao().getById(id);
            String sourceSha = student == null || student.photoPath == null ? null
                    : com.iritech.irissample.sync.data.StudentPhotoCodec
                            .sha256File(new java.io.File(student.photoPath));
            return (sourceSha != null
                    ? database.studentDao().updateEmbedding512WithSource(id, blob, sourceSha)
                    : database.studentDao().updateEmbedding512(id, blob)) == 1;
        }
        database.faceEmbeddingDao().insertOrUpdate(new FaceEmbeddingEntity(
                id, type, name, path, blob, System.currentTimeMillis()));
        return true;
    }

    @WorkerThread public DuplicateCheckResult registerFaceIfNoDuplicate(String id, String type, String name,
                                                                        String path, float[] embedding) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            registrationLock.lock();
            try {
                DuplicateCheckResult duplicate = checkDuplicateFace(embedding, type, id);
                if (duplicate.isDuplicate()) return duplicate;
                if (!saveFaceEmbedding(id, type, name, path, embedding)) {
                    throw new IllegalStateException("Face owner does not exist");
                }
                return DuplicateCheckResult.noDuplicate();
            } finally { registrationLock.unlock(); }
        }
    }

    /** Admin profile and its new embedding commit in the same physical database. */
    @WorkerThread public DuplicateCheckResult updateAdmin(String email, String newEmail, String password,
            String name, String dob, String phone, String gender, String path, String description, float[] embedding) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            registrationLock.lock();
            try {
                String[] originalPhoto = {null};
                DuplicateCheckResult result = database.runInTransaction(() -> {
                    SupportSQLiteDatabase db = database.getOpenHelper().getWritableDatabase();
                    com.iritech.irissample.AccessPolicy.requireAdminProfileWrite(context, db, email);
                    String id;
                    try (Cursor cursor = db.query("SELECT admin_id,photo_path FROM admin WHERE email = ?", new Object[]{email})) {
                        if (!cursor.moveToFirst()) throw new IllegalStateException("Tài khoản không còn tồn tại");
                        id = cursor.getString(0);
                        originalPhoto[0] = cursor.getString(1);
                    }
                    if (newEmail == null || !android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()) {
                        throw new IllegalArgumentException("Email không hợp lệ");
                    }
                    try (Cursor duplicateEmail = db.query("SELECT admin_id FROM admin WHERE email = ? COLLATE NOCASE AND admin_id != ?",
                            new Object[]{newEmail, id})) {
                        if (duplicateEmail.moveToFirst()) throw new IllegalArgumentException("Email đã được sử dụng");
                    }
                    try (Cursor duplicateStudent = db.query("SELECT student_id FROM students WHERE email = ? COLLATE NOCASE",
                            new Object[]{newEmail})) {
                        if (duplicateStudent.moveToFirst()) throw new IllegalArgumentException("Email đã được sử dụng");
                    }
                    if (embedding != null) {
                        float[] previous = getEmbedding(id, "admins");
                        if (previous != null && previous.length == embedding.length
                                && !(embedding.length == Mbf512SimilarityCalculator.VECTOR_DIMENSION
                                    ? Mbf512SimilarityCalculator.isMatch(previous, embedding)
                                    : FaceSimilarityCalculator.isMatch(previous, embedding))) {
                            throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                        }
                        DuplicateCheckResult duplicate = checkDuplicateFace(embedding, "admins", id);
                        if (duplicate.isDuplicate()) return duplicate;
                    }
                    // Capture the authorized actor before an email rename changes its lookup.
                    com.iritech.irissample.TransactionalOperationAudit.record(context, db,
                            com.iritech.irissample.TransactionalOperationAudit.Action.ADMIN_UPDATE, id, null);
                    if (embedding != null) auditFace(id, "admins", false);
                    ContentValues values = new ContentValues();
                    values.put("email", newEmail);
                    values.put("full_name", name);
                    values.put("date_of_birth", dob);
                    values.put("phone", phone);
                    values.put("gender", gender);
                    values.put("description", description);
                    if (path != null) values.put("photo_path", path);
                    if (password != null && !password.isEmpty()) values.put("password", hashPassword(password));
                    if (db.update("admin", SQLiteDatabase.CONFLICT_ABORT, values, "admin_id = ?", new Object[]{id}) != 1) {
                        throw new IllegalStateException("Không thể cập nhật tài khoản");
                    }
                    if (embedding != null) storeEmbedding(id, "admins", name, path, FaceEmbeddingConverter.fromFloatArray(embedding));
                    else {
                        FaceEmbeddingEntity stored = database.faceEmbeddingDao().getByEntityId(id, "admins");
                        if (stored != null) {
                            stored.setFullName(name);
                            database.faceEmbeddingDao().insertOrUpdate(stored);
                        }
                    }
                    return DuplicateCheckResult.noDuplicate();
                });
                if (!result.isDuplicate()) deleteUnreferencedPhoto(originalPhoto[0]);
                return result;
            } finally { registrationLock.unlock(); }
        }
    }

    private void deleteUnreferencedPhoto(String path) {
        if (path == null) return;
        try (Cursor references = database.getOpenHelper().getReadableDatabase().query(
                "SELECT 1 FROM students WHERE photo_path = ? UNION ALL SELECT 1 FROM admin WHERE photo_path = ? LIMIT 1",
                new Object[]{path, path})) {
            if (references.moveToFirst()) return;
            File old = new File(path).getCanonicalFile();
            String name = old.getName();
            if (!name.startsWith("avatar_") && !name.startsWith("face_") && !name.startsWith("temp_avatar_")) return;
            for (String type : new String[]{"students", "admins"}) {
                if (FacePhotoFiles.directory(context, type).getCanonicalFile().equals(old.getParentFile())) old.delete();
            }
        } catch (Exception e) {
            // Housekeeping must not turn a committed save into a reported failure.
            Log.w(TAG, "Could not remove an unused avatar", e);
        }
    }

    private static String hashPassword(String password) {
        return com.iritech.irissample.PasswordHash.create(password);
    }
    @WorkerThread public void deleteFaceEmbedding(String id, String type) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            validateType(type);
            registrationLock.lock();
            try {
                database.runInTransaction(() -> {
                    com.iritech.irissample.AccessPolicy.requireFaceWrite(context,
                            database.getOpenHelper().getWritableDatabase(), id, type);
                    boolean changed;
                    if ("students".equals(type)) {
                        StudentEntity owner = database.studentDao().getById(id);
                        changed = owner != null && owner.embedding != null
                                && database.studentDao().updateEmbedding(id, null) == 1;
                    } else changed = database.faceEmbeddingDao().deleteByEntityId(id, type) == 1;
                    if (changed) auditFace(id, type, true);
                });
            } finally { registrationLock.unlock(); }
        }
    }

    private void auditFace(String id, String type, boolean deleted) {
        com.iritech.irissample.TransactionalOperationAudit.Action action;
        if ("students".equals(type)) action = deleted
                ? com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_FACE_DELETE
                : com.iritech.irissample.TransactionalOperationAudit.Action.STUDENT_FACE_SAVE;
        else action = deleted
                ? com.iritech.irissample.TransactionalOperationAudit.Action.ADMIN_FACE_DELETE
                : com.iritech.irissample.TransactionalOperationAudit.Action.ADMIN_FACE_SAVE;
        com.iritech.irissample.TransactionalOperationAudit.record(context,
                database.getOpenHelper().getWritableDatabase(), action, id, null);
    }

    /** Import the first CV1 database, then derive only missing legacy vectors. */
    @WorkerThread public void syncLegacyDataIfRequired(Context ignored, FaceMatchHelper helper) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            registrationLock.lock();
            try {
                if (legacySynced) return;
                importPreviousFaceDatabase();
                for (StudentEntity student : database.studentDao().getAll()) {
                    if (!FaceSimilarityCalculator.isValidEmbedding(student.embedding)) {
                        indexLegacyPhoto(student.studentId, "students", student.fullName, student.photoPath, helper);
                    }
                }
                try (Cursor cursor = database.getOpenHelper().getReadableDatabase().query(
                        "SELECT admin_id,full_name,photo_path FROM admin")) {
                    while (cursor.moveToNext()) {
                        String id = cursor.getString(0);
                        if (!com.iritech.irissample.FaceEmbeddingValidator.isValid(getEmbedding(id, "admins"))) {
                            indexLegacyPhoto(id, "admins", cursor.getString(1), cursor.getString(2), helper);
                        }
                    }
                }
                legacySynced = true;
            } finally { registrationLock.unlock(); }
        }
    }

    private void importPreviousFaceDatabase() {
        SupportSQLiteDatabase db = database.getOpenHelper().getWritableDatabase();
        db.execSQL("CREATE TABLE IF NOT EXISTS cv1_import_state (id INTEGER NOT NULL PRIMARY KEY)");
        try (Cursor state = db.query("SELECT id FROM cv1_import_state WHERE id=1")) {
            if (state.moveToFirst()) return;
        }
        File oldFile = context.getDatabasePath("face_biometrics.db");
        database.runInTransaction(() -> {
            if (oldFile.exists()) {
                try (SQLiteDatabase old = SQLiteDatabase.openDatabase(oldFile.getPath(), null, SQLiteDatabase.OPEN_READONLY);
                     Cursor cursor = old.rawQuery("SELECT entity_id,user_type,full_name,photo_path,embedding_blob FROM face_embeddings", null)) {
                    while (cursor.moveToNext()) {
                        String id = cursor.getString(0), type = cursor.getString(1);
                        float[] vector = FaceEmbeddingConverter.toFloatArray(cursor.getBlob(4));
                        if (vector == null || (!"students".equals(type) && !"admins".equals(type))) continue;
                        boolean ownerExists;
                        try (Cursor owner = db.query("SELECT 1 FROM " + ("students".equals(type) ? "students WHERE student_id" : "admin WHERE admin_id")
                                + " = ?", new Object[]{id})) { ownerExists = owner.moveToFirst(); }
                        if (ownerExists && !com.iritech.irissample.FaceEmbeddingValidator.isValid(getEmbedding(id, type))) {
                            storeEmbedding(id, type, cursor.getString(2), cursor.getString(3), FaceEmbeddingConverter.fromFloatArray(vector));
                        }
                    }
                }
            }
            db.execSQL("INSERT INTO cv1_import_state(id) VALUES(1)");
        });
    }

    private void indexLegacyPhoto(String id, String type, String name, String recordedPath, FaceMatchHelper helper) {
        File file = recordedPath == null ? null : new File(recordedPath);
        if (file == null || !file.isFile()) {
            File root = context.getExternalFilesDir(null);
            if (root == null) root = context.getFilesDir();
            file = new File(new File(root, type), "avatar_" + id + ".jpg");
            if (!file.isFile()) file = new File(new File(root, type), "face_" + id + ".jpg");
        }
        if (!file.isFile()) return; // Keep the student; enroll their face later if the photo is missing.
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), bounds);
            bounds.inJustDecodeBounds = false;
            bounds.inSampleSize = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / bounds.inSampleSize > 512) bounds.inSampleSize *= 2;
            bitmap = BitmapFactory.decodeFile(file.getPath(), bounds);
            if (bitmap == null) { Log.w(TAG, "Unreadable legacy face image for " + id); return; }
            float[] vector = helper.getFaceEmbedding(bitmap);
            if (!FaceSimilarityCalculator.isValidEmbedding(vector)) {
                throw new IllegalStateException("Không thể chuyển vector cũ: " + id);
            }
            storeEmbedding(id, type, name, file.getPath(), FaceEmbeddingConverter.fromFloatArray(vector));
        } finally { if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle(); }
    }

    @WorkerThread public List<Mbf512Candidate> getMbf512Candidates() {
        registrationLock.lock();
        try {
            List<Mbf512Candidate> candidates = new ArrayList<>();
            for (StudentEntity s : database.studentDao().getStudentsWith512Embedding()) {
                if (s != null && Mbf512SimilarityCalculator.isValidEmbedding(s.embedding512)) {
                    candidates.add(new Mbf512Candidate(s.studentId, s.fullName, s.embedding512));
                }
            }
            return candidates;
        } finally { registrationLock.unlock(); }
    }

    /** A student face must not belong to another student or to any lecturer. */
    @WorkerThread public DuplicateCheckResult checkDuplicateFaceMbf512(float[] embedding512, String excludeId) {
        registrationLock.lock();
        try {
            DuplicateCheckResult student =
                    Mbf512FaceMatcher.findBestMatch(embedding512, getMbf512Candidates(), excludeId);
            if (student.isDuplicate()) return student;
            List<Mbf512Candidate> lecturers = new ArrayList<>();
            // A legacy 192D vector is skipped by the matcher: it cannot be compared with MBF 512D.
            for (FaceEmbeddingEntity face : getEmbeddings("admins")) {
                lecturers.add(new Mbf512Candidate(face.getEntityId(), face.getFullName(),
                        FaceEmbeddingConverter.toFloatArray(face.getEmbeddingBlob())));
            }
            // excludeId is a student ID, so it never excludes a lecturer.
            DuplicateCheckResult lecturer = Mbf512FaceMatcher.findBestMatch(embedding512, lecturers, null);
            return lecturer.isDuplicate() ? DuplicateCheckResult.lecturerDuplicate(lecturer.getMatchedEntityId(),
                    lecturer.getMatchedName(), lecturer.getSimilarity()) : student;
        } finally { registrationLock.unlock(); }
    }

    @WorkerThread public float[] getEmbedding512(String id) {
        StudentEntity student = students.getById(id);
        return student == null || student.deletedAt != null ? null : student.embedding512;
    }

    @WorkerThread public boolean saveFaceEmbedding512(String id, float[] embedding512) {
        if (!Mbf512SimilarityCalculator.isValidEmbedding(embedding512)) {
            throw new IllegalArgumentException("Invalid 512D embedding");
        }
        return saveFaceEmbedding(id, "students", null, null, embedding512);
    }

    @WorkerThread public void syncMbf512LegacyDataIfRequired(com.iritech.irissample.face.Mbf512EmbeddingHelper helper512) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            registrationLock.lock();
            try {
                if (helper512 == null) return;
                for (StudentEntity student : database.studentDao().getAll()) {
                    if (!Mbf512SimilarityCalculator.isValidEmbedding(student.embedding512)) {
                        indexMbf512LegacyPhoto(student.studentId, student.photoPath, helper512);
                    }
                }
            } finally { registrationLock.unlock(); }
        }
    }

    private void indexMbf512LegacyPhoto(String id, String recordedPath, com.iritech.irissample.face.Mbf512EmbeddingHelper helper512) {
        File file = recordedPath == null ? null : new File(recordedPath);
        if (file == null || !file.isFile()) {
            File root = context.getExternalFilesDir(null);
            if (root == null) root = context.getFilesDir();
            file = new File(new File(root, "students"), "avatar_" + id + ".jpg");
            if (!file.isFile()) file = new File(new File(root, "students"), "face_" + id + ".jpg");
        }
        if (!file.isFile()) return;
        Bitmap bitmap = null;
        Bitmap scaled = null;
        try {
            bitmap = BitmapFactory.decodeFile(file.getPath());
            if (bitmap == null) return;
            scaled = Bitmap.createScaledBitmap(bitmap, 112, 112, true);
            float[] vector = helper512.getFaceEmbedding(scaled);
            if (Mbf512SimilarityCalculator.isValidEmbedding(vector)) {
                saveFaceEmbedding512(id, vector);
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not index MBF512 embedding for legacy photo: " + id, e);
        } finally {
            if (scaled != null && !scaled.isRecycled()) scaled.recycle();
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }
}
