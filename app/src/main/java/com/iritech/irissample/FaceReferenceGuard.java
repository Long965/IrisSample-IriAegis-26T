package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.Cursor;
import android.graphics.BitmapFactory;

import com.iritech.irissample.database.face.FaceEmbeddingConverter;
import com.iritech.irissample.database.face.Mbf512EmbeddingConverter;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;

import java.io.File;

/**
 * Separates the strict Local Mode MBF reference check from the legacy/server
 * reference check. A photo file alone is never an MBF embedding.
 */
public final class FaceReferenceGuard {
    private FaceReferenceGuard() { }

    /** Strict guard for student Local Mode attendance: checks the selected 512D model before launching capture. */
    public static boolean hasMbf512ReferenceFace(Context context, DatabaseHelper db, String studentId) {
        if (context == null || db == null || studentId == null || studentId.trim().isEmpty()) {
            return false;
        }
        if (com.iritech.irissample.face.FaceModelConfig.isR50Active(context)) {
            android.database.sqlite.SQLiteDatabase sql = db.getReadableDatabase();
            try (Cursor exists = sql.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='face_embeddings_r50'", null)) {
                if (exists.moveToFirst()) {
                    try (Cursor c = sql.rawQuery("SELECT r.embedding_blob FROM face_embeddings_r50 r JOIN students s ON s.student_id=r.entity_id WHERE r.user_type='students' AND s.student_id=? AND s.deleted_at IS NULL",new String[]{studentId})) {
                        if (c.moveToFirst()) return Mbf512SimilarityCalculator.isValidEmbedding(
                                Mbf512EmbeddingConverter.toMbf512(c.getBlob(0)));
                    }
                }
                // Do not treat a profile avatar photo as an approved R50 face template.
                return false;
            } catch (RuntimeException unavailable) { return false; }
        }
        try (Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT embedding_512 FROM students WHERE student_id = ? AND deleted_at IS NULL LIMIT 1",
                new String[]{studentId})) {
            if (!cursor.moveToFirst() || cursor.isNull(0)) return false;
            byte[] blob = cursor.getBlob(0);
            return Mbf512SimilarityCalculator.isValidEmbedding(
                    Mbf512EmbeddingConverter.toMbf512(blob));
        } catch (Exception e) {
            android.util.Log.w("FaceReferenceGuard", "Cannot read MBF reference", e);
            return false;
        }
    }

    /**
     * Checks whether the student has an approved biometric template (R50, MBF 512D, or legacy 192D)
     * in local storage. Never accepts a bare profile avatar file as an attendance reference.
     */
    public static boolean hasApprovedFaceTemplate(Context context, DatabaseHelper db, String studentId) {
        if (context == null || db == null || studentId == null || studentId.trim().isEmpty()) {
            return false;
        }
        if (hasMbf512ReferenceFace(context, db, studentId)) return true;
        try (Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT embedding, embedding_512 FROM students WHERE student_id = ? AND deleted_at IS NULL LIMIT 1",
                new String[]{studentId})) {
            if (!cursor.moveToFirst()) return false;
            byte[] legacyBlob = cursor.isNull(0) ? null : cursor.getBlob(0);
            if (FaceSimilarityCalculator.isValidEmbedding(FaceEmbeddingConverter.toFloatArray(legacyBlob))) {
                return true;
            }
            byte[] mbfBlob = cursor.isNull(1) ? null : cursor.getBlob(1);
            return Mbf512SimilarityCalculator.isValidEmbedding(Mbf512EmbeddingConverter.toMbf512(mbfBlob));
        } catch (Exception e) {
            android.util.Log.w("FaceReferenceGuard", "Cannot read approved face template", e);
            return false;
        }
    }

    /**
     * Compatibility guard for existing Server Mode/photo-based flows.
     * Accepts a valid 192D or 512D vector, or a decodable stored photo.
     * Callers that perform Local Mode matching must use hasMbf512ReferenceFace.
     */
    public static boolean hasReferenceFace(Context context, DatabaseHelper db, String studentId) {
        if (context == null || db == null || studentId == null || studentId.trim().isEmpty()) {
            return false;
        }

        String photoPath = null;
        try (Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT embedding, embedding_512, photo_path FROM students WHERE student_id = ? AND deleted_at IS NULL LIMIT 1",
                new String[]{studentId})) {
            if (!cursor.moveToFirst()) return false;

            byte[] legacyBlob = cursor.isNull(0) ? null : cursor.getBlob(0);
            if (FaceSimilarityCalculator.isValidEmbedding(
                    FaceEmbeddingConverter.toFloatArray(legacyBlob))) {
                return true;
            }

            byte[] mbfBlob = cursor.isNull(1) ? null : cursor.getBlob(1);
            if (Mbf512SimilarityCalculator.isValidEmbedding(
                    Mbf512EmbeddingConverter.toMbf512(mbfBlob))) {
                return true;
            }
            photoPath = cursor.isNull(2) ? null : cursor.getString(2);
        } catch (Exception e) {
            android.util.Log.w("FaceReferenceGuard", "Cannot read reference data", e);
            return false;
        }

        if (isDecodableImage(photoPath)) return true;
        File root = context.getExternalFilesDir(null);
        if (root == null) root = context.getFilesDir();
        File dir = new File(root, FaceCaptureActivity.FOLDER_STUDENTS);
        return isDecodableImage(new File(dir, "avatar_" + studentId + ".jpg").getAbsolutePath())
                || isDecodableImage(new File(dir, "face_" + studentId + ".jpg").getAbsolutePath());
    }

    public static void showMissingReferenceDialog(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        new AlertDialog.Builder(activity)
                .setTitle("Chưa đăng ký khuôn mặt")
                .setMessage("Sinh viên chưa có khuôn mặt tham chiếu hợp lệ nên không thể điểm danh.\n\n"
                        + "Vui lòng đăng ký/cập nhật khuôn mặt trước khi điểm danh. "
                        + "Ảnh chụp trong lúc điểm danh hoặc ảnh đại diện chưa duyệt không được dùng để xác thực danh tính.")
                .setPositiveButton("Đã hiểu", null)
                .show();
    }

    public static void showPendingFaceDialog(Activity activity, Runnable openReview) {
        if (activity == null || activity.isFinishing()) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("Khuôn mặt đang chờ duyệt")
                .setMessage("Sinh viên đã gửi ảnh khuôn mặt nhưng chưa được giảng viên duyệt nên chưa thể điểm danh bằng khuôn mặt.\n\n"
                        + "Hãy duyệt khuôn mặt trước khi thực hiện điểm danh.")
                .setNegativeButton("Đóng", null);
        if (openReview != null) {
            builder.setPositiveButton("Duyệt khuôn mặt", (d, w) -> openReview.run());
        }
        builder.show();
    }

    public static void showServerFaceCheckError(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        new AlertDialog.Builder(activity)
                .setTitle("Chưa kiểm tra được khuôn mặt")
                .setMessage("Không thể kết nối máy chủ để kiểm tra trạng thái khuôn mặt của sinh viên. "
                        + "Vui lòng kiểm tra kết nối mạng và thử lại.")
                .setPositiveButton("Đã hiểu", null)
                .show();
    }

    private static boolean isDecodableImage(String path) {
        if (path == null || path.trim().isEmpty()) return false;
        File file = new File(path);
        if (!file.isFile() || file.length() <= 0) return false;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);
        return options.outWidth > 0 && options.outHeight > 0;
    }
}
