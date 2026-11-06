package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.*;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Persist a first-time face enrollment before either legacy attendance screen marks attendance. */
public final class FaceRegistrationSaver {
    private FaceRegistrationSaver() { }
    public static void saveStudent(Activity activity, String studentId, Intent result, Runnable onSaved) {
        String staged = result.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH);
        if (staged == null) { onSaved.run(); return; } // Verification has no new photo/vector to save.
        float[] vector = result.getFloatArrayExtra(FaceCaptureActivity.RESULT_FACE_EMBEDDING);
        Context context = activity.getApplicationContext();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        worker.execute(() -> {
            String prepared = null;
            try {
                if (!FaceSimilarityCalculator.isValidEmbedding(vector)) throw new IllegalArgumentException("Vector khuôn mặt không hợp lệ");
                FaceRepository repo = FaceRepository.getInstance(context);
                StudentEntity student = repo.students().getById(studentId);
                if (student == null) throw new IllegalStateException("Sinh viên không còn tồn tại");
                prepared = FacePhotoFiles.prepareCommit(context, "students", staged);
                student.photoPath = prepared;
                student.embedding = vector;
                if (repo.saveStudent(student, null, true, true).isDuplicate()) {
                    throw new IllegalArgumentException("Khuôn mặt đã được sinh viên khác sử dụng");
                }
                FacePhotoFiles.deleteTemp(staged);
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && !activity.isFinishing()) onSaved.run();
                });
            } catch (Exception e) {
                if (prepared != null) new File(prepared).delete();
                FacePhotoFiles.deleteTemp(staged);
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && !activity.isFinishing()) {
                        Toast.makeText(activity, e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
        worker.shutdown();
    }
}
