package com.iritech.irissample;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import com.iritech.irissample.database.face.Mbf512Candidate;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.Mbf512EmbeddingHelper;
import java.util.*;
import java.util.concurrent.*;

/** Supervised Local-mode candidate preview followed by mandatory individual liveness. */
@SuppressWarnings("deprecation")
public class GroupFaceActivity extends AppCompatActivity implements SurfaceHolder.Callback {
    private GroupFaceRepository repository;
    private Bundle identity;
    private String subject, verifying, verifiedName;
    private Camera camera;
    private int rotation;
    private SurfaceView preview;
    private LinearLayout rows;
    private ImageView image;
    private TextView status;
    private Button capture;
    private Switch kiosk;
    private boolean active, busy, capturing;
    private int generation;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Bitmap displayed;
    private android.speech.tts.TextToSpeech speech;
    private boolean speechReady;
    private AttendanceContextGuard.Monitor contextMonitor;

    static Intent intent(android.content.Context context, String subject) {
        return new Intent(context, GroupFaceActivity.class).putExtra("subject_id", subject)
                .putExtra("identity", ExistingStudentEnrollmentRepository.identity(context));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        subject = getIntent().getStringExtra("subject_id"); identity = getIntent().getBundleExtra("identity");
        if (identity == null) { finish(); return; }
        repository = new GroupFaceRepository(this, subject, identity);
        if (!repository.authorized()) { finish(); return; }
        LinearLayout content = FeatureUi.screen(this, getString(R.string.group_face_title));
        FeatureUi.text(content, getString(R.string.group_face_supervised));
        FeatureUi.button(content,getString(R.string.live_group_title)).setOnClickListener(v->{if(allowed())startActivity(LiveGroupActivity.intent(this,subject));});
        preview = new SurfaceView(this); preview.getHolder().addCallback(this);
        content.addView(preview, new LinearLayout.LayoutParams(-1, FeatureUi.dp(this, 240)));
        capture = FeatureUi.button(content, getString(R.string.group_face_capture));
        capture.setOnClickListener(v -> capture());
        kiosk = new Switch(this); kiosk.setText(R.string.group_face_kiosk); content.addView(kiosk);
        kiosk.setOnCheckedChangeListener((v, enabled) -> {
            handler.removeCallbacksAndMessages(null);
            generation++; busy = false; capture.setEnabled(true); releaseCamera(); openCamera();
            if (enabled) new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setMessage(R.string.group_face_kiosk_notice)
                    .setPositiveButton(android.R.string.ok, (d, w) -> schedule())
                    .setNegativeButton(android.R.string.cancel, (d, w) -> kiosk.setChecked(false))
                    .setOnCancelListener(d -> kiosk.setChecked(false)).show();
        });
        FeatureUi.button(content, getString(R.string.context_title)).setOnClickListener(v ->
                startActivity(AttendanceContextActivity.intent(this, subject)));
        status = FeatureUi.text(content, ""); FeatureUi.status(status);
        image = new ImageView(this); image.setAdjustViewBounds(true); image.setContentDescription(getString(R.string.group_face_preview));
        content.addView(image, new LinearLayout.LayoutParams(-1, -2));
        rows = new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL); content.addView(rows);
        speech = new android.speech.tts.TextToSpeech(this, code -> {
            if (code == android.speech.tts.TextToSpeech.SUCCESS && speech != null)
                speechReady = speech.setLanguage(new Locale("vi", "VN")) >= 0;
        });
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 63);
    }

    private boolean allowed() { return active && !isFinishing() && repository != null && repository.authorized(); }
    private void schedule() {
        if (allowed() && kiosk.isChecked() && verifying == null)
            handler.postDelayed(() -> { if (allowed() && kiosk.isChecked() && !busy) capture(); }, 2500);
    }

    private void openCamera() {
        if (!allowed() || camera != null || preview == null || preview.getHolder().getSurface() == null
                || !preview.getHolder().getSurface().isValid()
                || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            int index = -1; Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                int facing = kiosk != null && kiosk.isChecked()
                        ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
                if (info.facing == facing) { index = i; break; }
            }
            if (index < 0) throw new IllegalStateException();
            Camera.getCameraInfo(index, info); camera = Camera.open(index);
            int degrees = getWindowManager().getDefaultDisplay().getRotation() * 90;
            boolean front = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
            rotation = front ? (info.orientation + degrees) % 360 : (info.orientation - degrees + 360) % 360;
            camera.setDisplayOrientation(front ? (360 - rotation) % 360 : rotation);
            Camera.Parameters params = camera.getParameters();
            Camera.Size chosen = null;
            for (Camera.Size size : params.getSupportedPictureSizes())
                if ((long)size.width * size.height <= 2400000
                        && (chosen == null || size.width * size.height > chosen.width * chosen.height)) chosen = size;
            if (chosen == null) throw new IllegalStateException();
            params.setPictureSize(chosen.width, chosen.height); params.setRotation(0);
            if (params.getSupportedFocusModes() != null && params.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(params); camera.setPreviewDisplay(preview.getHolder()); camera.startPreview();
        } catch (Exception error) { releaseCamera(); if (status != null) status.setText(R.string.group_face_error); }
    }

    private void capture() {
        if (!allowed() || busy || camera == null) return;
        if (!AttendanceContextGuard.require(this, subject)) { kiosk.setChecked(false); return; }
        busy = true; capturing = true; capture.setEnabled(false); rows.removeAllViews();
        clearImage(); status.setText(R.string.group_face_busy);
        int request = ++generation;
        try { camera.takePicture(null, null, (jpeg, source) -> {
            capturing = false;
            if (!allowed() || request != generation) { busy = false; return; }
            try { source.startPreview(); } catch (RuntimeException ignored) { }
            final int orientation = rotation;
            worker.execute(() -> analyze(jpeg, orientation, request));
        }); } catch (RuntimeException error) { capturing = false; failed(request); }
    }

    private void analyze(byte[] jpeg, int orientation, int request) {
        Bitmap original = null, upright = null, annotated = null;
        FaceDetector detector = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options(); options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) throw new IllegalArgumentException();
            options.inSampleSize = 1;
            while ((long)(options.outWidth / options.inSampleSize) * (options.outHeight / options.inSampleSize) > 2400000)
                options.inSampleSize *= 2;
            options.inJustDecodeBounds = false; original = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (original == null) throw new IllegalArgumentException();
            Matrix rotate = new Matrix(); rotate.postRotate(orientation);
            upright = Bitmap.createBitmap(original, 0, 0, original.getWidth(), original.getHeight(), rotate, true);
            detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).setMinFaceSize(.05f).build());
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(upright, 0)), 20, TimeUnit.SECONDS);
            if (faces == null || faces.isEmpty() || faces.size() > 5) throw new IllegalArgumentException();
            Collections.sort(faces, (left, right) -> Integer.compare(left.getBoundingBox().left, right.getBoundingBox().left));
            List<Mbf512Candidate> roster = repository.candidates();
            if (roster.isEmpty()) throw new IllegalStateException();
            List<float[]> embeddings = new ArrayList<>();
            try (Mbf512EmbeddingHelper model = new Mbf512EmbeddingHelper(getApplicationContext())) {
                for (Face face : faces) {
                    float[] vector = null;
                    Rect box = face.getBoundingBox();
                    if (box.width() >= 100 && box.height() >= 100 && Math.abs(face.getHeadEulerAngleY()) < 25) {
                        List<PointF> landmarks = FaceAlignmentHelper.extractLandmarks(face);
                        if (landmarks != null) {
                            Bitmap aligned = FaceAlignmentHelper.align(upright, landmarks);
                            try { vector = model.getFaceEmbedding(aligned); } finally { aligned.recycle(); }
                        }
                    }
                    embeddings.add(vector);
                }
            }
            List<GroupFaceMatcher.Match> matches = GroupFaceMatcher.match(embeddings, roster);
            annotated = upright.copy(Bitmap.Config.ARGB_8888, true);
            Canvas canvas = new Canvas(annotated); Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStrokeWidth(Math.max(3, upright.getWidth() / 250f)); paint.setTextSize(Math.max(20, upright.getWidth()/45f));
            for (int i = 0; i < faces.size(); i++) {
                GroupFaceMatcher.Match match = matches.get(i); Rect box = faces.get(i).getBoundingBox();
                paint.setColor(match.studentId == null ? Color.YELLOW : Color.GREEN);
                paint.setStyle(Paint.Style.STROKE); canvas.drawRect(box, paint); paint.setStyle(Paint.Style.FILL);
                String label = (i+1) + ": " + (match.studentId == null ? "?" : match.name)
                        + (match.studentId == null ? "" : String.format(Locale.ROOT, " (cos %.2f)", match.similarity));
                canvas.drawText(label, Math.max(0, box.left), Math.max(paint.getTextSize(), box.top), paint);
            }
            Bitmap ready = annotated; annotated = null;
            handler.post(() -> show(ready, matches, request));
        } catch (Exception error) { handler.post(() -> failed(request)); }
        finally {
            Arrays.fill(jpeg, (byte)0);
            if (detector != null) detector.close();
            if (annotated != null) annotated.recycle();
            if (upright != null && upright != original) upright.recycle();
            if (original != null) original.recycle();
        }
    }

    private void show(Bitmap bitmap, List<GroupFaceMatcher.Match> matches, int request) {
        if (!allowed() || request != generation) { bitmap.recycle(); return; }
        busy = false; capture.setEnabled(true); clearImage(); displayed = bitmap; image.setImageBitmap(bitmap);
        status.setText(R.string.group_face_review);
        for (int i = 0; i < matches.size(); i++) {
            GroupFaceMatcher.Match row = matches.get(i);
            FeatureUi.text(rows, row.studentId == null ? getString(row.ambiguous ? R.string.group_face_ambiguous : R.string.group_face_unknown, i+1)
                    : getString(R.string.group_face_candidate, i+1, row.name, row.studentId));
            if (row.studentId != null) FeatureUi.button(rows, getString(R.string.group_face_verify, row.name))
                    .setOnClickListener(v -> verify(row));
        }
        if (kiosk.isChecked() && matches.size() == 1 && matches.get(0).studentId != null) verify(matches.get(0));
        else if (kiosk.isChecked()) schedule();
    }

    private void verify(GroupFaceMatcher.Match row) {
        if (!allowed() || busy || verifying != null || !repository.enrolled(row.studentId)
                || !AttendanceContextGuard.require(this, subject)) return;
        verifying = row.studentId; verifiedName = row.name; handler.removeCallbacksAndMessages(null); releaseCamera();
        Intent intent = new Intent(this, FaceCaptureActivity.class)
                .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, row.studentId)
                .putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_CHECKIN)
                .putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_STUDENTS).putExtra("subject_id", subject);
        startActivityForResult(intent, 64);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != 64) return;
        String id = verifying, name = verifiedName; verifying = null; verifiedName = null;
        if (id == null || !repository.authorized()) return;
        if (result != RESULT_OK || data == null || !data.getBooleanExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, false)
                || !id.equals(data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID))
                || data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH) != null) {
            status.setText(R.string.group_face_not_recorded); kiosk.setChecked(false); return;
        }
        busy = true;
        final String sourceKind=kiosk.isChecked()?"KIOSK_FACE":"GROUP_FACE";
        worker.execute(() -> {
            boolean success = false;
            try { success = repository.recordVerified(id,sourceKind); }
            catch (RuntimeException ignored) { }
            boolean written = success;
            handler.post(() -> {
                if (!repository.authorized() || isDestroyed() || isFinishing()) return;
                busy = false;
                capture.setEnabled(true);
                String message = written ? getString(R.string.group_face_recorded, name) : getString(R.string.group_face_not_recorded);
                status.setText(message);
                if (written && speechReady) speech.speak(message, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "attendance");
                if (!written) kiosk.setChecked(false); else schedule();
            });
        });
    }

    private void failed(int request) {
        if (request != generation || !allowed()) return;
        busy = false; capture.setEnabled(true); status.setText(R.string.group_face_error); kiosk.setChecked(false);
    }
    private void clearImage() { if (image != null) image.setImageDrawable(null); if (displayed != null) { displayed.recycle(); displayed = null; } }
    private void releaseCamera() { if (camera != null) { try { camera.stopPreview(); } catch (RuntimeException ignored) { } camera.release(); camera = null; } }
    public void surfaceCreated(SurfaceHolder holder) { openCamera(); }
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }
    public void surfaceDestroyed(SurfaceHolder holder) { releaseCamera(); }
    @Override protected void onResume() {
        super.onResume(); active = true;
        if (repository == null || !repository.authorized()) { finish(); return; }
        if (capture != null) capture.setEnabled(!busy && verifying == null);
        contextMonitor = new AttendanceContextGuard.Monitor(this, subject);
        openCamera(); if (kiosk != null && !busy) schedule();
    }
    @Override protected void onPause() {
        active = false; generation++; handler.removeCallbacksAndMessages(null); releaseCamera();
        if (contextMonitor != null) { contextMonitor.close(); contextMonitor = null; }
        capturing = false; busy = false;
        if (speech != null) speech.stop(); super.onPause();
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants); if (code == 63) openCamera();
    }
    @Override protected void onDestroy() {
        generation++; handler.removeCallbacksAndMessages(null); worker.shutdown(); clearImage();
        if (speech != null) speech.shutdown(); super.onDestroy();
    }
}
