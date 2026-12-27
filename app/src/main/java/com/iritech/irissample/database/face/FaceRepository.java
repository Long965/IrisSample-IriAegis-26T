package com.iritech.irissample.database.face;

import com.iritech.irissample.face.FaceModelConfig;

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
        return saveStudentInternal(student, subjectId, edit, newPhoto, false, null);
    }

    @WorkerThread public DuplicateCheckResult saveStudentWithPassword(StudentEntity student, String subjectId,
                                                                      boolean edit, boolean newPhoto) {
        return saveStudentInternal(student, subjectId, edit, newPhoto, true, null);
    }

    @WorkerThread public DuplicateCheckResult saveStudentWithPassword(StudentEntity student,
            String subjectId, boolean edit, boolean newPhoto, float[] r50) {
        return saveStudentInternal(student, subjectId, edit, newPhoto, true, r50);
    }

    private DuplicateCheckResult saveStudentInternal(StudentEntity student, String subjectId,
                                                     boolean edit, boolean newPhoto, boolean rawPassword, float[] r50) {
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
                        if (student.embedding != null && (r50 == null || getEmbeddingR50(student.studentId, "students") == null)) {
                            float[] previous = getEmbedding(student.studentId, "students");
                            if (FaceSimilarityCalculator.isValidEmbedding(previous) && !FaceSimilarityCalculator.isMatch(previous, student.embedding)) {
                                throw new IllegalArgumentException("Khuôn mặt không khớp với sinh viên hiện tại");
                            }
                            DuplicateCheckResult duplicate = r50 != null ? DuplicateCheckResult.noDuplicate() : checkDuplicateFace(student.embedding, "students", student.studentId);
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
                    if (newPhoto && r50 != null) {
                        if (!Mbf512SimilarityCalculator.isValidEmbedding(r50))
                            throw new IllegalArgumentException("Vector R50 không hợp lệ");
                        float[] prior = getEmbeddingR50(student.studentId, "students");
                        if (prior != null && !Mbf512SimilarityCalculator.isMatch(prior, r50, FaceModelConfig.getMatchThreshold(context)))
                            throw new IllegalArgumentException("Khuôn mặt R50 không khớp sinh viên");
                        if (prior == null && original != null && original.deletedAt == null
                                && original.embedding512 != null && !FaceSimilarityCalculator.isValidEmbedding(original.embedding))
                            throw new IllegalArgumentException("Cần chuyển đổi hồ sơ cũ hoặc đặt lại khuôn mặt trước khi ghi danh R50");
                        DuplicateCheckResult match = checkDuplicateFaceR50(r50, "students", student.studentId);
                        if (match.isDuplicate()) return match;
                    }
                    if (rawPassword) students.saveWithPassword(student, subjectId, edit, newPhoto);
                    else students.save(student, subjectId, edit, newPhoto);
                    if (newPhoto && r50 != null && !saveFaceEmbeddingR50(student.studentId, "students", student.fullName, r50))
                        throw new IllegalStateException("Không lưu được mẫu R50");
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
        return updateAdminInternal(email,newEmail,password,name,dob,phone,gender,path,description,embedding,false);
    }

    @WorkerThread public DuplicateCheckResult updateAdminActive(String email, String newEmail, String password,
            String name, String dob, String phone, String gender, String path, String description, float[] embedding) {
        return updateAdminInternal(email,newEmail,password,name,dob,phone,gender,path,description,embedding,FaceModelConfig.isR50Active(context));
    }

    private DuplicateCheckResult updateAdminInternal(String email, String newEmail, String password,
            String name, String dob, String phone, String gender, String path, String description, float[] embedding, boolean r50) {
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
                        float[] previous = r50 ? getEmbeddingR50(id,"admins") : getEmbedding(id, "admins");
                        if (r50 && previous == null && Mbf512SimilarityCalculator.isValidEmbedding(getEmbedding(id,"admins")))
                            throw new IllegalArgumentException("Không thể xác minh mẫu giảng viên cũ. Hãy cập nhật hồ sơ bằng model cũ trước.");
                        if (previous != null && previous.length == embedding.length
                                && !(embedding.length == Mbf512SimilarityCalculator.VECTOR_DIMENSION
                                    ? Mbf512SimilarityCalculator.isMatch(previous, embedding)
                                    : FaceSimilarityCalculator.isMatch(previous, embedding))) {
                            throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                        }
                        DuplicateCheckResult duplicate = r50 ? checkDuplicateFaceR50(embedding, "admins", id) : checkDuplicateFace(embedding, "admins", id);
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
                    if (embedding != null) {
                        if (r50) {
                            if (!saveFaceEmbeddingR50(id, "admins", name, embedding))
                                throw new IllegalStateException("Không lưu được mẫu R50");
                        } else storeEmbedding(id, "admins", name, path, FaceEmbeddingConverter.fromFloatArray(embedding));
                    }
                    else {
                        FaceEmbeddingEntity stored = database.faceEmbeddingDao().getByEntityId(id, "admins");
                        if (stored != null) {
                            db.execSQL("UPDATE face_embeddings SET full_name=? WHERE user_type='admins' AND entity_id=?", new Object[]{name,id});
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
                        boolean hadR50 = owner != null && getEmbeddingR50(id, "students") != null;
                        ensureR50Table(database.getOpenHelper().getWritableDatabase());
                        database.getOpenHelper().getWritableDatabase().execSQL("DELETE FROM face_embeddings_r50 WHERE user_type='students' AND entity_id=?",new Object[]{id});
                        if (owner != null) database.studentDao().updateEmbedding512(id, null);
                        changed = owner != null && owner.embedding != null
                                && database.studentDao().updateEmbedding(id, null) == 1;
                        changed = changed || hadR50 || (owner != null && owner.embedding512 != null);
                    } else {
                        boolean hadAdmin = getEmbeddingR50(id, type) != null;
                        database.getOpenHelper().getWritableDatabase().execSQL("DELETE FROM face_embeddings_r50 WHERE user_type='admins' AND entity_id=?",new Object[]{id});
                        changed = database.faceEmbeddingDao().deleteByEntityId(id, type) == 1 || hadAdmin;
                    }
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
    // ==================== R50 (512D) ISOLATED STORAGE ====================

    public static void ensureR50Table(SupportSQLiteDatabase db) {
        R50Schema.ensure(db::execSQL);
    }
    @WorkerThread public float[] getEmbeddingR50(String id, String type) {
        validateType(type);
        if (id == null || id.trim().isEmpty()) return null;
        registrationLock.lock();
        try {
            SupportSQLiteDatabase db = database.getOpenHelper().getWritableDatabase();
            ensureR50Table(db);
            try (Cursor cursor = db.query(
                    "SELECT embedding_blob FROM face_embeddings_r50 WHERE entity_id = ? AND user_type = ? LIMIT 1",
                    new Object[]{id, type})) {
                if (!cursor.moveToFirst()) return null;
                return Mbf512EmbeddingConverter.toMbf512(cursor.getBlob(0));
            }
        } finally { registrationLock.unlock(); }
    }

    @WorkerThread public boolean saveFaceEmbeddingR50(String id, String type, String name, float[] embeddingR50) {
        validateType(type);
        byte[] blob = Mbf512EmbeddingConverter.fromMbf512(embeddingR50);
        if (id == null || id.trim().isEmpty() || blob == null) {
            throw new IllegalArgumentException("Invalid face identity or R50 512D embedding");
        }
        registrationLock.lock();
        try {
            SupportSQLiteDatabase db = database.getOpenHelper().getWritableDatabase();
            ensureR50Table(db);
            ContentValues cv = new ContentValues();
            cv.put("entity_id", id);
            cv.put("user_type", type);
            cv.put("full_name", name);
            cv.put("embedding_blob", blob);
            cv.put("updated_at", System.currentTimeMillis());
            return db.insert("face_embeddings_r50", SQLiteDatabase.CONFLICT_REPLACE, cv) != -1;
        } finally { registrationLock.unlock(); }
    }

    @WorkerThread public List<Mbf512Candidate> getR50Candidates(String type) {
        validateType(type);
        registrationLock.lock();
        try {
            SupportSQLiteDatabase db = database.getOpenHelper().getWritableDatabase();
            ensureR50Table(db);
            List<Mbf512Candidate> candidates = new ArrayList<>();
            try (Cursor cursor = db.query(
                    "SELECT entity_id, full_name, embedding_blob FROM face_embeddings_r50 WHERE user_type = ? ORDER BY entity_id",
                    new Object[]{type})) {
                while (cursor.moveToNext()) {
                    float[] vec = Mbf512EmbeddingConverter.toMbf512(cursor.getBlob(2));
                    if (Mbf512SimilarityCalculator.isValidEmbedding(vec)) {
                        candidates.add(new Mbf512Candidate(cursor.getString(0), cursor.getString(1), vec));
                    }
                }
            }
            return candidates;
        } finally { registrationLock.unlock(); }
    }

    @WorkerThread public DuplicateCheckResult checkDuplicateFaceR50(float[] embeddingR50, String type, String excludeId) {
        registrationLock.lock();
        try {
            DuplicateCheckResult match = Mbf512FaceMatcher.findBestMatch(embeddingR50, getR50Candidates(type), excludeId);
            if (match.isDuplicate()) return match;
            boolean student = "students".equals(type);
            DuplicateCheckResult other = Mbf512FaceMatcher.findBestMatch(embeddingR50,
                    getR50Candidates(student ? "admins" : "students"), null);
            if (!other.isDuplicate()) return match;
            return student ? DuplicateCheckResult.lecturerDuplicate(other.getMatchedEntityId(),other.getMatchedName(),other.getSimilarity())
                    : DuplicateCheckResult.studentDuplicate(other.getMatchedEntityId(),other.getMatchedName(),other.getSimilarity());
        } finally { registrationLock.unlock(); }
    }

    @WorkerThread public void prepareActiveReference(String id, String type,
            com.iritech.irissample.face.Face512EmbeddingExtractor model) {
        if (!(model instanceof com.iritech.irissample.face.R50EmbeddingHelper) || id == null) return;
        validateType(type);
        registrationLock.lock();
        try {
            if (getEmbeddingR50(id,type) != null) return;
            String query = "students".equals(type)
                    ? "SELECT full_name,photo_path FROM students WHERE student_id=? AND deleted_at IS NULL"
                    : "SELECT full_name,photo_path FROM admin WHERE admin_id=?";
            try (Cursor c = database.getOpenHelper().getReadableDatabase().query(query,new Object[]{id})) {
                if (c.moveToFirst() && !c.isNull(1))
                    indexR50LegacyPhoto(id,type,c.getString(0),c.getString(1),
                            (com.iritech.irissample.face.R50EmbeddingHelper)model);
            }
        } finally { registrationLock.unlock(); }
    }

    private volatile boolean r50Indexed;
    @WorkerThread public void prepareActiveGallery(com.iritech.irissample.face.Face512EmbeddingExtractor helper) {
        if (helper instanceof com.iritech.irissample.face.R50EmbeddingHelper)
            syncR50LegacyDataIfRequired((com.iritech.irissample.face.R50EmbeddingHelper) helper);
    }

    @WorkerThread public void syncR50LegacyDataIfRequired(com.iritech.irissample.face.R50EmbeddingHelper helperR50) {
        registrationLock.lock();
        try {
            if (helperR50 == null || r50Indexed) return;
            for (StudentEntity student : database.studentDao().getAll()) {
                if (student.deletedAt == null && !Mbf512SimilarityCalculator.isValidEmbedding(getEmbeddingR50(student.studentId, "students"))) {
                    indexR50LegacyPhoto(student.studentId, "students", student.fullName, student.photoPath, helperR50);
                }
            }
            try (Cursor cursor = database.getOpenHelper().getReadableDatabase().query(
                    "SELECT admin_id, full_name, photo_path FROM admin")) {
                while (cursor.moveToNext()) {
                    String id = cursor.getString(0);
                    if (!Mbf512SimilarityCalculator.isValidEmbedding(getEmbeddingR50(id, "admins"))) {
                        indexR50LegacyPhoto(id, "admins", cursor.getString(1), cursor.getString(2), helperR50);
                    }
                }
            }
            r50Indexed = true;
        } finally { registrationLock.unlock(); }
    }

    private void indexR50LegacyPhoto(String id, String type, String name, String recordedPath,
                                     com.iritech.irissample.face.R50EmbeddingHelper helperR50) {
        File file = recordedPath == null ? null : new File(recordedPath);
        // Do not re-enrol a deleted face from an orphaned avatar file.
        if (file == null || !file.isFile()) return;
        Bitmap bitmap = null;
        Bitmap scaled = null;
        try {
            bitmap = BitmapFactory.decodeFile(file.getPath());
            if (bitmap == null) return;
            scaled = Bitmap.createScaledBitmap(bitmap, 112, 112, true);
            float[] vector = helperR50.getFaceEmbedding(scaled);
            if (Mbf512SimilarityCalculator.isValidEmbedding(vector)) {
                saveFaceEmbeddingR50(id, type, name, vector);
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not index R50 embedding for legacy photo: " + id, e);
        } finally {
            if (scaled != null && !scaled.isRecycled()) scaled.recycle();
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    @WorkerThread public float[] getActive512Embedding(String id, String type) {
        if (com.iritech.irissample.face.FaceModelConfig.isR50Active(context)) {
            return getEmbeddingR50(id, type);
        }
        return "students".equals(type) ? getEmbedding512(id) : getEmbedding(id, "admins");
    }

    @WorkerThread public boolean saveActive512Embedding(String id, String type, String name, float[] embedding512) {
        if (com.iritech.irissample.face.FaceModelConfig.isR50Active(context)) {
            return saveFaceEmbeddingR50(id, type, name, embedding512);
        }
        if ("students".equals(type)) return saveFaceEmbedding512(id, embedding512);
        return saveFaceEmbedding(id, "admins", name, null, embedding512);
    }

    @WorkerThread public DuplicateCheckResult checkDuplicateActive512(float[] embedding512, String type, String excludeId) {
        if (com.iritech.irissample.face.FaceModelConfig.isR50Active(context)) {
            return checkDuplicateFaceR50(embedding512, type, excludeId);
        }
        if ("students".equals(type)) return checkDuplicateFaceMbf512(embedding512, excludeId);
        return checkDuplicateFace(embedding512, "admins", excludeId);
    }
}
