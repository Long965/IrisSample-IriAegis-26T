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
    private boolean frontCamera;
    private SurfaceView preview;
    private LinearLayout rows;
    private ImageView image;
    private TextView status;
    private Button capture;
    private Switch kiosk;
    private boolean active, busy, capturing;
    /** Group photos keep more pixels per face; the single-person kiosk loop stays light. */
    private static final long GROUP_PIXELS = 8500000, KIOSK_PIXELS = 2400000;
    private int generation;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Bitmap displayed;
    private android.speech.tts.TextToSpeech speech;
    private boolean speechReady;
    private AttendanceContextGuard.Monitor contextMonitor;
    private static final int BURST = 3;
    private final GroupRoll roll = new GroupRoll();
    private LinearLayout rollRows;
    private Mbf512EmbeddingHelper model;

    private static final class Shot {
        Bitmap annotated;
        List<GroupFaceMatcher.Match> matches;
        int[] hints;
        Bitmap[] faces;
    }
    /** Worker-confined results of one press of the capture button. */
    private static final class Burst {
        final List<Shot> shots = new ArrayList<>();
        int error = R.string.group_face_error;
    }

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
        FeatureUi.explain(FeatureUi.text(content, getString(R.string.group_face_supervised)));
        FeatureUi.button(content,getString(R.string.live_group_title)).setOnClickListener(v->{if(allowed())startActivity(LiveGroupActivity.intent(this,subject));});
        preview = new SurfaceView(this); preview.getHolder().addCallback(this);
        content.addView(preview, new LinearLayout.LayoutParams(-1, FeatureUi.dp(this, 240)));
        capture = FeatureUi.button(content, getString(R.string.group_face_capture));
        capture.setOnClickListener(v -> capture());
        FeatureUi.button(content, getString(R.string.camera_switch)).setOnClickListener(v -> {
            if (!allowed() || busy || capturing || verifying != null) return;
            frontCamera = !frontCamera; handler.removeCallbacksAndMessages(null);
            generation++; releaseCamera(); openCamera(); if (kiosk != null && kiosk.isChecked()) schedule();
        });
        kiosk = new Switch(this); kiosk.setText(R.string.group_face_kiosk); content.addView(kiosk);
        kiosk.setOnCheckedChangeListener((v, enabled) -> {
            frontCamera = enabled; // Kiosk faces the students; the teacher can still flip it.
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
        rollRows = new LinearLayout(this); rollRows.setOrientation(LinearLayout.VERTICAL); content.addView(rollRows, content.indexOfChild(image));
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
                int facing = frontCamera
                        ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
                if (info.facing == facing) { index = i; break; }
            }
            if (index < 0) { // The phone has no camera on that side: use the one it has.
                frontCamera = !frontCamera;
                for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                    Camera.getCameraInfo(i, info);
                    if (info.facing == (frontCamera ? Camera.CameraInfo.CAMERA_FACING_FRONT
                            : Camera.CameraInfo.CAMERA_FACING_BACK)) { index = i; break; }
                }
            }
            if (index < 0) throw new IllegalStateException();
            Camera.getCameraInfo(index, info); camera = Camera.open(index);
            int degrees = getWindowManager().getDefaultDisplay().getRotation() * 90;
            boolean front = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
            rotation = front ? (info.orientation + degrees) % 360 : (info.orientation - degrees + 360) % 360;
            camera.setDisplayOrientation(front ? (360 - rotation) % 360 : rotation);
            Camera.Parameters params = camera.getParameters();
            Camera.Size chosen = null;
            long limit = kiosk != null && kiosk.isChecked() ? KIOSK_PIXELS : GROUP_PIXELS;
            for (Camera.Size size : params.getSupportedPictureSizes())
                if ((long)size.width * size.height <= limit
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
        busy = true; capture.setEnabled(false); rows.removeAllViews();
        clearImage(); status.setText(R.string.group_face_busy);
        shoot(++generation, 0, kiosk.isChecked() ? null : new Burst());
    }

    /** The group photo takes several frames so a blink or turned head in one can be recovered. */
    private void shoot(int request, int index, Burst burst) {
        if (!allowed() || request != generation || camera == null) return;
        capturing = true;
        try { camera.takePicture(null, null, (jpeg, source) -> {
            capturing = false;
            if (!allowed() || request != generation) { busy = false; return; }
            try { source.startPreview(); } catch (RuntimeException ignored) { }
            final int orientation = rotation;
            boolean last = burst == null || index == BURST - 1;
            worker.execute(() -> analyze(jpeg, orientation, request, burst, last));
            if (!last) handler.postDelayed(() -> shoot(request, index + 1, burst), 500);
        }); } catch (RuntimeException error) { capturing = false; failed(request); }
    }

    private void analyze(byte[] jpeg, int orientation, int request, Burst burst, boolean last) {
        Bitmap original = null, upright = null, annotated = null;
        FaceDetector detector = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options(); options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) throw new IllegalArgumentException();
            options.inSampleSize = 1;
            while ((long)(options.outWidth / options.inSampleSize) * (options.outHeight / options.inSampleSize) > GROUP_PIXELS)
                options.inSampleSize *= 2;
            options.inJustDecodeBounds = false; original = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            if (original == null) throw new IllegalArgumentException();
            Matrix rotate = new Matrix(); rotate.postRotate(orientation);
            upright = Bitmap.createBitmap(original, 0, 0, original.getWidth(), original.getHeight(), rotate, true);
            if (upright != original) { original.recycle(); original = null; }
            detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).setMinFaceSize(.05f).build());
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(upright, 0)), 20, TimeUnit.SECONDS);
            if (faces == null || faces.isEmpty() || faces.size() > 5) {
                if (burst == null) handler.post(() -> failed(request, R.string.group_face_count_error));
                else burst.error = R.string.group_face_count_error;
                return;
            }
            Collections.sort(faces, (left, right) -> Integer.compare(left.getBoundingBox().left, right.getBoundingBox().left));
            List<Mbf512Candidate> roster = repository.candidates();
            if (roster.isEmpty()) throw new IllegalStateException();
            List<float[]> embeddings = new ArrayList<>();
            int[] hints = new int[faces.size()];
            {
                if (model == null) model = new Mbf512EmbeddingHelper(getApplicationContext());
                for (Face face : faces) {
                    float[] vector = null;
                    Rect box = face.getBoundingBox();
                    int index = embeddings.size();
                    hints[index] = FaceQualityHint.reason(box.width(), box.height(), face.getHeadEulerAngleY(), 0, 25, 1);
                    if (hints[index] == 0) {
                        List<PointF> landmarks = FaceAlignmentHelper.extractLandmarks(face);
                        if (landmarks != null) {
                            Bitmap aligned = FaceAlignmentHelper.align(upright, landmarks);
                            try { vector = model.getFaceEmbedding(aligned); } finally { aligned.recycle(); }
                        } else hints[index] = R.string.face_hint_unclear;
                    }
                    embeddings.add(vector);
                }
            }
            List<GroupFaceMatcher.Match> matches = GroupFaceMatcher.match(embeddings, roster);
            float scale = Math.min(1f, 1600f / Math.max(upright.getWidth(), upright.getHeight()));
            annotated = Bitmap.createBitmap(Math.round(upright.getWidth() * scale),
                    Math.round(upright.getHeight() * scale), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(annotated); Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.scale(scale, scale); canvas.drawBitmap(upright, 0, 0, paint);
            paint.setStrokeWidth(Math.max(3, upright.getWidth() / 250f)); paint.setTextSize(Math.max(20, upright.getWidth()/45f));
            for (int i = 0; i < faces.size(); i++) {
                GroupFaceMatcher.Match match = matches.get(i); Rect box = faces.get(i).getBoundingBox();
                paint.setColor(match.studentId == null ? Color.YELLOW : Color.GREEN);
                paint.setStyle(Paint.Style.STROKE); canvas.drawRect(box, paint); paint.setStyle(Paint.Style.FILL);
                String label = (i+1) + ": " + (match.studentId != null ? match.name : hints[i] != 0 ? getString(hints[i]) : "?")
                        + (match.studentId == null ? "" : String.format(Locale.ROOT, " (cos %.2f)", match.similarity));
                canvas.drawText(label, Math.max(0, box.left), Math.max(paint.getTextSize(), box.top), paint);
            }
            if (burst == null) {
                Bitmap ready = annotated; annotated = null;
                handler.post(() -> show(ready, matches, hints, request));
            } else {
                Shot shot = new Shot(); shot.matches = matches; shot.hints = hints; shot.faces = new Bitmap[faces.size()];
                for (int i = 0; i < faces.size(); i++)
                    if (matches.get(i).studentId != null) shot.faces[i] = thumbnail(upright, faces.get(i).getBoundingBox());
                shot.annotated = annotated; annotated = null; burst.shots.add(shot);
            }
        } catch (Exception | OutOfMemoryError error) { if (burst == null) handler.post(() -> failed(request)); }
        finally {
            Arrays.fill(jpeg, (byte)0);
            if (detector != null) detector.close();
            if (annotated != null) annotated.recycle();
            if (upright != null && upright != original) upright.recycle();
            if (original != null) original.recycle();
            if (burst != null && last) handler.post(() -> finish(burst, request));
        }
    }

    private static Bitmap thumbnail(Bitmap source, Rect box) {
        Rect area = new Rect(box);
        if (!area.intersect(0, 0, source.getWidth(), source.getHeight())) return null;
        Bitmap crop = Bitmap.createBitmap(source, area.left, area.top, area.width(), area.height());
        float scale = Math.min(1f, 160f / Math.max(area.width(), area.height()));
        Bitmap small = Bitmap.createScaledBitmap(crop, Math.max(1, Math.round(area.width() * scale)),
                Math.max(1, Math.round(area.height() * scale)), true);
        // The caller recycles the photo, so never hand back the photo itself.
        if (small == source) return source.copy(Bitmap.Config.ARGB_8888, false);
        if (small != crop && crop != source) crop.recycle();
        return small;
    }

    private void finish(Burst burst, int request) {
        if (!allowed() || request != generation) return;
        if (burst.shots.isEmpty()) { failed(request, burst.error); return; }
        Shot best = null;
        int most = -1;
        for (Shot shot : burst.shots) {
            int known = 0;
            for (int i = 0; i < shot.matches.size(); i++) {
                GroupFaceMatcher.Match match = shot.matches.get(i);
                if (match.studentId == null) continue;
                known++;
                roll.see(match.studentId, match.name, match.margin >= LiveGroupActivity.AUTO_MARGIN, shot.faces[i]);
            }
            if (known > most) { most = known; best = shot; }
        }
        for (Shot shot : burst.shots) if (shot != best) shot.annotated.recycle();
        clearImage(); displayed = best.annotated; image.setImageBitmap(displayed);
        rows.removeAllViews();
        for (int i = 0; i < best.matches.size(); i++) {
            GroupFaceMatcher.Match match = best.matches.get(i);
            if (match.studentId != null) continue;
            FeatureUi.text(rows, best.hints[i] != 0 ? getString(R.string.group_face_hint_row, i+1, getString(best.hints[i]))
                    : getString(match.ambiguous ? R.string.group_face_ambiguous : R.string.group_face_unknown, i+1));
        }
        busy = false; capture.setEnabled(true);
        status.setText(R.string.group_face_review);
        refreshRoll();
    }

    /** Loads registration photos and today's attendance off the screen thread, then redraws. */
    private void refreshRoll() {
        if (worker.isShutdown()) return;
        List<String> listed = new ArrayList<>();
        for (GroupRoll.Entry entry : roll.entries()) listed.add(entry.id);
        worker.execute(() -> {
            Map<String, Bitmap> references = new HashMap<>();
            Set<String> done = new HashSet<>();
            List<String[]> students;
            try {
                students = repository.students();
                for (String[] student : students) {
                    if (repository.recordedToday(student[0])) done.add(student[0]);
                    else if (listed.contains(student[0])) {
                        Bitmap reference = ImageCache.loadBitmapSafe(student[2], 200, 200);
                        if (reference != null) references.put(student[0], reference);
                    }
                }
            } catch (RuntimeException error) { return; }
            handler.post(() -> {
                if (isDestroyed() || isFinishing() || !repository.authorized()) return;
                renderRoll(students, references, done);
            });
        });
    }

    private void renderRoll(List<String[]> students, Map<String, Bitmap> references, Set<String> done) {
        rollRows.removeAllViews();
        for (String id : done) roll.remove(id);
        List<GroupRoll.Entry> sure = new ArrayList<>(), review = new ArrayList<>();
        for (GroupRoll.Entry entry : roll.entries()) {
            entry.reference = references.get(entry.id);
            (entry.sure() ? sure : review).add(entry);
        }
        if (!sure.isEmpty() || !review.isEmpty()) plain(getString(R.string.group_roll_tap));
        section(R.string.group_roll_sure, sure);
        section(R.string.group_roll_review, review);
        List<String> missing = new ArrayList<>();
        for (String[] student : students)
            if (!done.contains(student[0]) && !roll.contains(student[0])) missing.add(student[1]);
        if (!roll.entries().isEmpty()) {
            Button save = FeatureUi.button(rollRows, getString(R.string.group_roll_save, roll.checkedIds().size()));
            save.setTag("save");
            save.setEnabled(!roll.checkedIds().isEmpty());
            save.setOnClickListener(v -> confirmSave());
            FeatureUi.button(rollRows, getString(R.string.group_roll_clear)).setOnClickListener(v -> {
                if (busy) return;
                roll.clear(); refreshRoll();
            });
        }
        FeatureUi.text(rollRows, getString(R.string.group_roll_done, done.size(), students.size()));
        if (!missing.isEmpty())
            FeatureUi.text(rollRows, getString(R.string.group_roll_missing, missing.size(), android.text.TextUtils.join(", ", missing)));
    }

    private void plain(String value) {
        TextView text = FeatureUi.text(rollRows, value);
        text.setBackground(null);
        text.setPadding(0, 0, 0, 0);
        ((LinearLayout.LayoutParams) text.getLayoutParams()).bottomMargin = FeatureUi.dp(this, 8);
    }

    private void section(int title, List<GroupRoll.Entry> entries) {
        if (entries.isEmpty()) return;
        plain(getString(title, entries.size()));
        for (GroupRoll.Entry entry : entries) {
            LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(photo(entry.face, R.string.group_roll_face));
            row.addView(photo(entry.reference, R.string.group_roll_reference));
            CheckBox box = new CheckBox(this); box.setText(entry.name + "\n" + entry.id); box.setChecked(entry.checked());
            box.setOnCheckedChangeListener((view, checked) -> {
                entry.choose(checked);
                View save = rollRows.findViewWithTag("save");
                if (save instanceof Button) {
                    ((Button) save).setText(getString(R.string.group_roll_save, roll.checkedIds().size()));
                    save.setEnabled(!roll.checkedIds().isEmpty());
                }
            });
            row.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
            rollRows.addView(row);
            // Tapping either photo runs the individual live check for that student.
            for (int i = 0; i < 2; i++) {
                View picture = row.getChildAt(i);
                picture.setContentDescription(getString(R.string.group_face_verify, entry.name));
                picture.setOnClickListener(v -> verify(new GroupFaceMatcher.Match(entry.id, entry.name, false)));
            }
        }
    }

    private ImageView photo(Bitmap bitmap, int description) {
        ImageView view = new ImageView(this);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(FeatureUi.dp(this, 64), FeatureUi.dp(this, 64));
        size.setMargins(0, FeatureUi.dp(this, 4), FeatureUi.dp(this, 8), FeatureUi.dp(this, 4));
        view.setLayoutParams(size); view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setBackgroundColor(Color.LTGRAY); view.setImageBitmap(bitmap);
        view.setContentDescription(getString(description));
        return view;
    }

    private void confirmSave() {
        List<String> ids = roll.checkedIds();
        if (!allowed() || busy || ids.isEmpty() || !AttendanceContextGuard.require(this, subject)) return;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(getString(R.string.group_roll_confirm, ids.size()))
                .setPositiveButton(android.R.string.ok, (d, w) -> saveChecked(ids))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    void saveChecked(List<String> ids) {
        if (!allowed() || busy) return;
        busy = true; capture.setEnabled(false);
        worker.execute(() -> {
            List<String> finished = new ArrayList<>();
            int saved = 0, failures = 0;
            for (String id : ids) {
                try {
                    if (repository.recordedToday(id)) finished.add(id);
                    else if (repository.recordConfirmed(id)) { finished.add(id); saved++; }
                    else failures++;
                } catch (RuntimeException error) { failures++; }
            }
            final int written = saved, failed = failures;
            handler.post(() -> {
                if (isDestroyed() || isFinishing() || !repository.authorized()) return;
                busy = false; capture.setEnabled(true);
                for (String id : finished) roll.remove(id);
                status.setText(getString(R.string.group_roll_saved, written, finished.size() - written, failed));
                refreshRoll();
            });
        });
    }

    private void show(Bitmap bitmap, List<GroupFaceMatcher.Match> matches, int[] hints, int request) {
        if (!allowed() || request != generation) { bitmap.recycle(); return; }
        busy = false; capture.setEnabled(true); clearImage(); displayed = bitmap; image.setImageBitmap(bitmap);
        status.setText(R.string.group_face_review);
        for (int i = 0; i < matches.size(); i++) {
            GroupFaceMatcher.Match row = matches.get(i);
            FeatureUi.text(rows, row.studentId == null && hints[i] != 0
                    ? getString(R.string.group_face_hint_row, i+1, getString(hints[i]))
                    : row.studentId == null ? getString(row.ambiguous ? R.string.group_face_ambiguous : R.string.group_face_unknown, i+1)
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
                if (written) { roll.remove(id); refreshRoll(); }
                if (written && speechReady) speech.speak(message, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "attendance");
                if (!written) kiosk.setChecked(false); else schedule();
            });
        });
    }

    private void failed(int request) { failed(request, R.string.group_face_error); }
    private void failed(int request, int message) {
        if (request != generation || !allowed()) return;
        busy = false; capture.setEnabled(true); kiosk.setChecked(false); status.setText(message);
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
        generation++; handler.removeCallbacksAndMessages(null);
        if (!worker.isShutdown()) worker.execute(() -> { if (model != null) { try { model.close(); } catch (Exception ignored) { } model = null; } });
        worker.shutdown(); clearImage();
        if (speech != null) speech.shutdown(); super.onDestroy();
    }
}
