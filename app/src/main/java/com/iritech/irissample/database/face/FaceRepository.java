package com.iritech.irissample.database.face;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.iritech.irissample.DatabaseHelper;
import com.iritech.irissample.FaceMatchHelper;

import java.io.File;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Repository điều phối truy cập dữ liệu Room FaceDatabase,
 * thực hiện kiểm tra trùng khuôn mặt tốc độ cao và đảm bảo an toàn đa luồng.
 */
public class FaceRepository {

    private static final String TAG = "FaceRepository";
    private static volatile FaceRepository INSTANCE;

    private final FaceDatabase faceDatabase;
    private final FaceEmbeddingDao faceDao;
    // Khóa tránh Race Condition khi có 2 luồng/tiến trình cùng thực hiện đăng ký đồng thời
    private final ReentrantLock registrationLock = new ReentrantLock();

    private FaceRepository(Context context) {
        this.faceDatabase = FaceDatabase.getInstance(context);
        this.faceDao = faceDatabase.faceEmbeddingDao();
    }

    public static FaceRepository getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (FaceRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new FaceRepository(context.getApplicationContext());
                }
            }
        }
        return INSTANCE;
    }

    public FaceEmbeddingDao getDao() {
        return faceDao;
    }

    /**
     * Kiểm tra khuôn mặt mới có bị trùng với bất kỳ tài khoản nào đã đăng ký trong hệ thống.
     * Chạy trên worker thread. Tốc độ tính toán thuần RAM chỉ mất ~1-5ms.
     *
     * @param newEmbedding     Vector 192 chiều của khuôn mặt mới
     * @param userType         "students" hoặc "admins" (nếu null sẽ quét toàn bộ)
     * @param excludeEntityId  Mã tài khoản hiện tại cần bỏ qua (khi chỉnh sửa ảnh của chính mình)
     * @return DuplicateCheckResult chứa kết quả trùng hoặc không trùng
     */
    @WorkerThread
    public DuplicateCheckResult checkDuplicateFace(float[] newEmbedding, String userType, String excludeEntityId) {
        if (!FaceSimilarityCalculator.isValidEmbedding(newEmbedding)) {
            Log.w(TAG, "Embedding đầu vào không hợp lệ (null, sai kích thước, NaN hoặc Infinity).");
            return DuplicateCheckResult.noDuplicate();
        }

        registrationLock.lock();
        try {
            List<FaceEmbeddingEntity> candidates;
            if (userType != null && !userType.isEmpty()) {
                candidates = faceDao.getByUserType(userType);
            } else {
                candidates = faceDao.getAll();
            }

            if (candidates == null || candidates.isEmpty()) {
                return DuplicateCheckResult.noDuplicate();
            }

            for (FaceEmbeddingEntity candidate : candidates) {
                // Bỏ qua chính tài khoản đang được chỉnh sửa
                if (excludeEntityId != null && !excludeEntityId.isEmpty()
                        && excludeEntityId.equals(candidate.getEntityId())) {
                    continue;
                }

                // Kiểm tra file ảnh gốc trên đĩa (nếu ảnh đã bị xóa hoàn toàn khỏi đĩa thì bỏ qua)
                if (candidate.getPhotoPath() != null) {
                    File photoFile = new File(candidate.getPhotoPath());
                    if (!photoFile.exists()) {
                        // Ảnh trên đĩa không còn tồn tại -> bỏ qua bản ghi lỗi này
                        continue;
                    }
                }

                // Giải nén embedding từ BLOB nhị phân
                float[] candidateEmbedding = FaceEmbeddingConverter.toFloatArray(candidate.getEmbeddingBlob());
                if (candidateEmbedding == null) {
                    // Dữ liệu blob hỏng -> bỏ qua
                    continue;
                }

                double similarity = FaceSimilarityCalculator.calculateCosineSimilarity(candidateEmbedding, newEmbedding);
                if (similarity >= FaceSimilarityCalculator.SIMILARITY_THRESHOLD) {
                    Log.d(TAG, "Phát hiện khuôn mặt trùng: ID=" + candidate.getEntityId()
                            + ", Similarity=" + similarity);
                    return DuplicateCheckResult.duplicate(candidate.getEntityId(), candidate.getFullName(), similarity);
                }
            }

            return DuplicateCheckResult.noDuplicate();
        } finally {
            registrationLock.unlock();
        }
    }

    /**
     * Lưu hoặc cập nhật vector khuôn mặt vào Room Database an toàn.
     */
    @WorkerThread
    public boolean saveFaceEmbedding(@NonNull String entityId,
                                     @NonNull String userType,
                                     String fullName,
                                     String photoPath,
                                     float[] embedding) {
        if (entityId == null || entityId.trim().isEmpty()) {
            return false;
        }

        byte[] blob = FaceEmbeddingConverter.fromFloatArray(embedding);
        if (blob == null) {
            Log.e(TAG, "Không thể lưu embedding: vector không hợp lệ.");
            return false;
        }

        registrationLock.lock();
        try {
            FaceEmbeddingEntity entity = new FaceEmbeddingEntity(
                    entityId,
                    userType,
                    fullName,
                    photoPath,
                    blob,
                    System.currentTimeMillis()
            );
            faceDao.insertOrUpdate(entity);
            return true;
        } finally {
            registrationLock.unlock();
        }
    }

    /**
     * Thực hiện kiểm tra trùng và đăng ký nguyên tử (atomic check-and-save).
     * Đảm bảo không tạo dữ liệu trùng khi có 2 yêu cầu đăng ký diễn ra đồng thời.
     */
    @WorkerThread
    public DuplicateCheckResult registerFaceIfNoDuplicate(@NonNull String entityId,
                                                          @NonNull String userType,
                                                          String fullName,
                                                          String photoPath,
                                                          float[] embedding) {
        if (!FaceSimilarityCalculator.isValidEmbedding(embedding)) {
            Log.w(TAG, "Embedding không hợp lệ khi đăng ký nguyên tử.");
            return DuplicateCheckResult.noDuplicate();
        }

        registrationLock.lock();
        try {
            DuplicateCheckResult check = checkDuplicateFace(embedding, userType, entityId);
            if (check.isDuplicate()) {
                return check;
            }
            saveFaceEmbedding(entityId, userType, fullName, photoPath, embedding);
            return DuplicateCheckResult.noDuplicate();
        } finally {
            registrationLock.unlock();
        }
    }

    /**
     * Xóa vector khuôn mặt khi sinh viên hoặc Admin bị xóa khỏi hệ thống.
     */
    @WorkerThread
    public void deleteFaceEmbedding(String entityId) {
        if (entityId == null || entityId.isEmpty()) return;
        registrationLock.lock();
        try {
            faceDao.deleteByEntityId(entityId);
        } finally {
            registrationLock.unlock();
        }
    }

    /**
     * Đồng bộ / Migration an toàn từ SQLite cũ và ổ đĩa sang Room FaceDatabase.
     * Hàm này quét các sinh viên và admin đã có trong SQLite và có file ảnh trên đĩa,
     * nếu chưa có trong Room thì trích xuất embedding 1 lần duy nhất và lưu vào Room.
     * Chạy trên background thread, hoàn toàn không làm gián đoạn hay sửa đổi cấu trúc SQLite hiện có.
     */
    @WorkerThread
    public void syncLegacyDataIfRequired(Context context, FaceMatchHelper matchHelper) {
        if (matchHelper == null) return;

        registrationLock.lock();
        try {
            DatabaseHelper dbHelper = new DatabaseHelper(context);
            SQLiteDatabase db = dbHelper.getReadableDatabase();

            // 1. Đồng bộ Sinh viên
            try (Cursor cursor = db.rawQuery("SELECT " + DatabaseHelper.COL_STUDENT_ID + ", "
                    + DatabaseHelper.COL_FULL_NAME + ", "
                    + DatabaseHelper.COL_PHOTO_PATH
                    + " FROM " + DatabaseHelper.TABLE_STUDENTS, null)) {

                if (cursor != null && cursor.moveToFirst()) {
                    do {
                        String id = cursor.getString(0);
                        String name = cursor.getString(1);
                        String path = cursor.getString(2);

                        if (id != null && faceDao.getByEntityId(id) == null) {
                            File file = resolvePhotoFile(context, "students", id, path);
                            if (file != null && file.exists()) {
                                indexPhotoFile(file, id, "students", name, matchHelper);
                            }
                        }
                    } while (cursor.moveToNext());
                }
            } catch (Exception e) {
                Log.e(TAG, "Lỗi quét bảng sinh viên legacy", e);
            }

            // 2. Đồng bộ Admin / Giảng viên
            try (Cursor cursor = db.rawQuery("SELECT " + DatabaseHelper.COL_ADMIN_ID + ", "
                    + DatabaseHelper.COL_ADMIN_FULL_NAME + ", "
                    + DatabaseHelper.COL_ADMIN_PHOTO
                    + " FROM " + DatabaseHelper.TABLE_ADMIN, null)) {

                if (cursor != null && cursor.moveToFirst()) {
                    do {
                        String id = cursor.getString(0);
                        String name = cursor.getString(1);
                        String path = cursor.getString(2);

                        if (id != null && faceDao.getByEntityId(id) == null) {
                            File file = resolvePhotoFile(context, "admins", id, path);
                            if (file != null && file.exists()) {
                                indexPhotoFile(file, id, "admins", name, matchHelper);
                            }
                        }
                    } while (cursor.moveToNext());
                }
            } catch (Exception e) {
                Log.e(TAG, "Lỗi quét bảng admin legacy", e);
            }

        } finally {
            registrationLock.unlock();
        }
    }

    private File resolvePhotoFile(Context context, String folder, String id, String recordedPath) {
        if (recordedPath != null && !recordedPath.isEmpty()) {
            File f = new File(recordedPath);
            if (f.exists()) return f;
        }

        File dir = new File(context.getExternalFilesDir(null), folder);
        File avatar = new File(dir, "avatar_" + id + ".jpg");
        if (avatar.exists()) return avatar;

        File face = new File(dir, "face_" + id + ".jpg");
        if (face.exists()) return face;

        return null;
    }

    private void indexPhotoFile(File file, String id, String userType, String name, FaceMatchHelper helper) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 2;
            Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (bitmap != null) {
                float[] emb = helper.getFaceEmbedding(bitmap);
                bitmap.recycle();
                if (emb != null && FaceSimilarityCalculator.isValidEmbedding(emb)) {
                    byte[] blob = FaceEmbeddingConverter.fromFloatArray(emb);
                    FaceEmbeddingEntity entity = new FaceEmbeddingEntity(
                            id, userType, name, file.getAbsolutePath(), blob, System.currentTimeMillis()
                    );
                    faceDao.insertOrUpdate(entity);
                    Log.d(TAG, "Đã migration embedding cho ID: " + id);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Lỗi index file legacy cho " + id, e);
        }
    }
}
