package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PointF;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.face.FaceLandmark;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.Face512EmbeddingExtractor;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.FaceModelConfig;

import java.util.Arrays;
import java.util.List;

/** Local student attendance verifies with active 512D model (MBF or R50) and records attendance. */
final class FaceAttendance {
    private FaceAttendance() {}

    static boolean verifyAndRecord(Context context, String studentId, String subjectId,
                                   String password, Bitmap croppedFace) {
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        if (db.verifyCheckinPassword(studentId, password) == null || croppedFace == null) {
            return false;
        }

        FaceRepository repo = FaceRepository.getInstance(context);


        FaceDetector detector = FaceDetection.getClient(
                new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                        .build());
        Bitmap aligned = null;
        Face512EmbeddingExtractor helper = null;
        try {
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(croppedFace, 0)));
            if (faces == null || faces.size() != 1) return false;
            List<PointF> landmarks = landmarks(faces.get(0));
            if (landmarks == null) return false;
            aligned = FaceAlignmentHelper.align(croppedFace, landmarks);
            helper = FaceModelConfig.createActiveExtractor(context);
            repo.prepareActiveReference(studentId, "students", helper);
            float[] reference = repo.getActive512Embedding(studentId, "students");
            if (!Mbf512SimilarityCalculator.isValidEmbedding(reference)) return false;
            if (!FaceVerification.matches512(helper, reference, aligned, FaceModelConfig.getMatchThreshold(context))) {
                return false;
            }
            return AttendanceRecorder.record(context, studentId, subjectId);
        } catch (Exception e) {
            android.util.Log.e("FaceAttendance", "512D attendance verification failed", e);
            return false;
        } finally {
            if (aligned != null && !aligned.isRecycled()) aligned.recycle();
            try { if (helper != null) helper.close(); }
            catch (Exception e) { android.util.Log.w("FaceAttendance", "Cannot close 512D helper", e); }
            detector.close();
        }
    }

    private static List<PointF> landmarks(Face face) {
        FaceLandmark left = face.getLandmark(FaceLandmark.LEFT_EYE);
        FaceLandmark right = face.getLandmark(FaceLandmark.RIGHT_EYE);
        FaceLandmark nose = face.getLandmark(FaceLandmark.NOSE_BASE);
        FaceLandmark mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT);
        FaceLandmark mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT);
        if (left == null || right == null || nose == null || mouthLeft == null || mouthRight == null) {
            return null;
        }
        return Arrays.asList(
                new PointF(left.getPosition().x, left.getPosition().y),
                new PointF(right.getPosition().x, right.getPosition().y),
                new PointF(nose.getPosition().x, nose.getPosition().y),
                new PointF(mouthLeft.getPosition().x, mouthLeft.getPosition().y),
                new PointF(mouthRight.getPosition().x, mouthRight.getPosition().y));
    }
}
