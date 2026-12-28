package com.iritech.irissample;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.lifecycle.ViewModelProvider;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.io.FileOutputStream;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Synthetic data only. No network, camera, model, or real student records. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class QrFlowRobolectricTest {
    private static final String SUBJECT = "\"subject_id\":\"C1\",\"subject_name\":\"Cơ sở dữ liệu\"";
    private static final String SCAN = "{" + SUBJECT
            + ",\"ticket\":\"fixture\",\"ticket_seconds\":120,\"already_checked_in\":false}";
    private static final String SUCCESS = "{" + SUBJECT
            + ",\"status\":\"created\",\"checkin_date\":\"2026-12-07\",\"checkin_time\":\"08:05\"}";
    private static final String CODE = "IRIQR1.demo-session.12345.synthetic-for-render-only";
    private static final String QR = "{" + SUBJECT
            + ",\"qr_session_id\":\"demo-session\",\"code\":\"" + CODE + "\",\"refresh_in\":9,"
            + "\"rotate_seconds\":15,\"expires_at\":\"2026-12-07T01:30:00Z\",\"checked_in\":8,\"enrolled\":32,"
            + "\"recent\":[{\"student_id\":\"S1\",\"full_name\":\"Nguyễn Minh An\",\"checkin_time\":\"08:05\"},"
            + "{\"student_id\":\"S2\",\"full_name\":\"Trần Thị Hoa\",\"checkin_time\":\"08:04\"},"
            + "{\"student_id\":\"S3\",\"full_name\":\"Lê Ngọc Ánh\",\"checkin_time\":\"08:03\"},"
            + "{\"student_id\":\"S4\",\"full_name\":\"Đặng Quang Huy\",\"checkin_time\":\"08:02\"},"
            + "{\"student_id\":\"S5\",\"full_name\":\"Phạm Nhật Nam\",\"checkin_time\":\"08:01\"}]}";

    private Context context;
    private AndroidSyncPrefs prefs;
    private int previousMode;
    private ActivityController<Scan> controller;

    public static class Scan extends QrScanActivity {
        int submissions;
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_StudentDetail);
            super.onCreate(state);
        }
        @Override void submit(byte[] image) {
            assertTrue(image.length > 0);
            submissions++;
        }
    }

    @Before public void setup() {
        previousMode = AppCompatDelegate.getDefaultNightMode();
        context = RuntimeEnvironment.getApplication();
        clear();
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:1/");
    }

    private void clear() {
        StudentSession.clear();
        AccessPolicy.clearSession(context);
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        clear();
        AppCompatDelegate.setDefaultNightMode(previousMode);
    }

    private void login(String id) {
        StudentIdentity identity = new StudentIdentity();
        identity.accountId = "account-" + id;
        identity.studentId = id;
        identity.email = id + "@example.invalid";
        identity.fullName = "Nguyễn Minh An";
        identity.role = "STUDENT";
        StudentSession.login(context, identity, "fixture", "fixture", () -> true);
    }

    private static JSONObject parsed(int status, String body) {
        JSONObject[] received = new JSONObject[1];
        QrApi.parse(status, body, (data, error, left) -> {
            assertNull(error);
            assertEquals(-1, left);
            received[0] = data;
        });
        assertNotNull(received[0]);
        return received[0];
    }

    @Test public void parsesAllSuccessResponses() {
        assertEquals(CODE, parsed(201, QR).optString("code"));
        assertEquals(5, parsed(200, QR).optJSONArray("recent").length());
        assertTrue(parsed(200, "{\"closed\":true}").optBoolean("closed"));
        assertEquals(120, parsed(200, SCAN).optInt("ticket_seconds"));
        assertEquals("08:05", parsed(201, SUCCESS).optString("checkin_time"));
        assertEquals("already_exists", parsed(200, SUCCESS.replace("created", "already_exists")).optString("status"));
    }

    @Test public void errorsGiveSpecificVietnameseGuidanceAndNeverExposeServerMessage() {
        error(404, "QR_CLOSED", "mở phiên mới");
        error(400, "QR_INVALID", "không hợp lệ");
        error(410, "QR_EXPIRED", "quét mã mới");
        error(403, "NOT_ENROLLED", "kiểm tra danh sách");
        error(409, "NOT_CLASS_TIME", "lịch học");
        assertTrue(QrApi.message("NOT_CLASS_TIME", -1).contains("15 phút"));
        error(409, "FACE_NOT_REGISTERED", "đăng ký");
        error(429, "TOO_MANY_ATTEMPTS", "quá nhiều lần");
        error(410, "TICKET_EXPIRED", "quét lại");
        error(422, "FACE_NOT_MATCHED", "2 lượt");
        error(422, "INVALID_FACE", "đủ sáng");
        error(409, "CHECKIN_CANCELLED", "đã hủy");
        assertTrue(QrApi.message("FACE_NOT_MATCHED", 0).contains("hết lượt"));
        assertTrue(QrApi.message("NETWORK", -1).contains("kiểm tra mạng"));
        assertTrue(QrApi.message("SERVICE_UNAVAILABLE", -1).contains("thử lại sau"));
        assertTrue(QrApi.message("UNAUTHORIZED", -1).contains("đăng nhập lại"));
        assertError(503, "{}", "SERVICE_UNAVAILABLE", -1);
        assertError(401, "{}", "UNAUTHORIZED", -1);
        assertError(200, "malformed", "INVALID_RESPONSE", -1);
        assertError(200, null, "INVALID_RESPONSE", -1);
        assertFalse(QrApi.message(null, -1).isEmpty());
    }

    private static void error(int status, String code, String hint) {
        boolean mismatch = "FACE_NOT_MATCHED".equals(code);
        String details = mismatch ? ",\"details\":{\"attempts_left\":2}" : "";
        String body = "{\"error\":{\"code\":\"" + code + "\",\"message\":\"raw diagnostic\"" + details + "}}";
        int left = mismatch ? 2 : -1;
        assertError(status, body, code, left);
        String message = QrApi.message(code, left);
        assertTrue(code, message.contains(hint));
        assertFalse(message.contains("raw diagnostic"));
    }

    private static void assertError(int status, String body, String expected, int attempts) {
        String[] received = new String[1];
        QrApi.parse(status, body, (data, code, left) -> {
            assertNull(data);
            assertEquals(attempts, left);
            received[0] = code;
        });
        assertEquals(expected, received[0]);
    }

    private Scan scanned() throws Exception {
        login("S1");
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(android.Manifest.permission.CAMERA);
        Intent intent = new Intent(context, Scan.class)
                .putExtra(FaceCaptureActivity.EXTRA_QR_IDENTITY, StudentSession.current(context).qrIdentity);
        controller = Robolectric.buildActivity(Scan.class, intent).setup();
        Scan scan = controller.get();
        assertFalse(scan.isFinishing());
        QrScanActivity.Flow flow = new ViewModelProvider(scan).get(QrScanActivity.Flow.class);
        flow.scanned(parsed(200, SCAN));
        flow.changed.setValue(true);
        return scan;
    }

    private static TextView find(View root, String label) {
        if (root instanceof TextView && ((TextView) root).getText().toString().contains(label))
            return (TextView) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private Scan startCapture() throws Exception {
        Scan scan = scanned();
        TextView verify = find(scan.findViewById(android.R.id.content), "Xác minh khuôn mặt");
        assertNotNull(verify);
        assertTrue(verify.performClick());
        Intent capture = Shadows.shadowOf(scan).getNextStartedActivity();
        assertNotNull(capture);
        assertEquals(FaceCaptureActivity.class.getName(), capture.getComponent().getClassName());
        assertEquals(FaceCaptureActivity.MODE_QR_CHECKIN, capture.getStringExtra(FaceCaptureActivity.EXTRA_MODE));
        assertTrue(capture.getBooleanExtra(FaceCaptureActivity.EXTRA_REQUIRE_LIVENESS, false));
        assertFalse(capture.getBooleanExtra(FaceCaptureActivity.EXTRA_ENABLE_MBF, false));
        assertEquals(StudentSession.current(scan).qrIdentity, capture.getStringExtra(FaceCaptureActivity.EXTRA_QR_IDENTITY));
        return scan;
    }

    private static Intent result(boolean failed) {
        float[] synthetic = new float[512];
        synthetic[0] = 1;
        return new Intent().putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, true)
                .putExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, failed)
                .putExtra(FaceCaptureActivity.RESULT_FACE_JPEG, new byte[]{1, 2, 3})
                .putExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING, synthetic);
    }

    @Test public void photoContractsDoNotTransmitLocalVectors() throws Exception {
        byte[] jpeg = {1, 2, 3};
        okhttp3.MultipartBody scan = QrApi.photoBody("test-ticket", jpeg);
        okhttp3.MultipartBody registration = QrApi.photoBody(null, jpeg);
        java.util.Arrays.fill(jpeg, (byte) 0);
        assertEquals(2, scan.size());
        assertTrue(scan.part(0).headers().get("Content-Disposition").contains("name=\"ticket\""));
        assertTrue(scan.part(1).headers().get("Content-Disposition").contains("name=\"image\""));
        assertEquals(1, registration.size());
        assertTrue(registration.part(0).headers().get("Content-Disposition").contains("name=\"photo\""));
        okio.Buffer bytes = new okio.Buffer();
        scan.part(1).body().writeTo(bytes);
        assertEquals(1, bytes.readByte());
        assertFalse(QrApi.validPhoto(new byte[5 * 1024 * 1024 + 1]));
        assertFalse(QrApi.validPhoto(new byte[0]));
        JSONObject capabilities = new JSONObject().put("enabled", true).put("protocol", "IRIAEGIS_QR_V1")
                .put("capture_contract", "LOCAL_ACTIVE_PASSIVE_PHOTO_V1")
                .put("verification_contract", "SERVER_R50_PHOTO_V1").put("face_model", "r50")
                .put("checkin_content_type", "multipart/form-data").put("context_contract", "IRIAEGIS_CONTEXT_V1");
        assertTrue(QrApi.supportsPhoto(capabilities));
        assertFalse(QrApi.supportsPhoto(capabilities.put("face_model", "mbf")));
    }

    @Test public void oldEnrollmentAndQualityErrorsNeedANewPhoto() throws Exception {
        StudentFaceModel face = new StudentFaceModel();
        face.apply(false, 200, "{\"registered\":true,\"pending\":false,\"needs_update\":true}");
        assertEquals(StudentFaceModel.State.MISSING, face.state.getValue());
        JSONObject error = new JSONObject().put("code", "FACE_QUALITY_FAILED")
                .put("details", new JSONObject().put("reason", "BLURRY"));
        QrApi.parse(422, new JSONObject().put("error", error).toString(), (data, code, attempts) -> {
            assertEquals("BLURRY", code);
            assertTrue(QrApi.message(code, attempts).contains("mờ"));
        });
    }

    @Test public void automaticIdentificationUsesOriginalServerTimeAndRejectsWrongSubject() {
        com.google.gson.JsonObject data = new com.google.gson.JsonObject();
        data.addProperty("student_id", "test-student");
        data.addProperty("subject_id", "test-course");
        data.addProperty("checkin_date", "2026-12-30");
        data.addProperty("checkin_time", "09:05:00");
        data.addProperty("created", false);
        data.addProperty("already_checked_in", true);
        data.addProperty("status", "already_exists");
        ServerFaceRequest.State state = ServerFaceRequest.identified(data, "test-course");
        assertEquals(ServerFaceRequest.ALREADY, state.message);
        assertEquals("09:05:00", state.checkinTime);
        assertEquals("30/12/2026", state.checkinDate);
        assertNull(ServerFaceRequest.identified(data, "other"));
        data.addProperty("created", true);
        assertNull(ServerFaceRequest.identified(data, "test-course"));
        data.addProperty("already_checked_in", false);
        data.addProperty("status", "created");
        assertEquals(ServerFaceRequest.Phase.SUCCESS, ServerFaceRequest.identified(data, "test-course").phase);
    }

    @Test public void doubleResultSubmitsOnce() throws Exception {
        Scan scan = startCapture();
        Intent data = result(false);
        data.removeExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING);
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, data);
        assertFalse(data.hasExtra(FaceCaptureActivity.RESULT_FACE_JPEG));
        assertFalse(data.hasExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING));
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, result(false));
        assertEquals(1, scan.submissions);
        controller.recreate();
        controller.get().onActivityResult(Scan.FACE, Activity.RESULT_OK, result(false));
        assertEquals(0, controller.get().submissions);
    }

    @Test public void expiredTicketRequiresScanningAgain() throws Exception {
        Scan scan = startCapture();
        new ViewModelProvider(scan).get(QrScanActivity.Flow.class).deadline = 0;
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, result(false));
        assertEquals(0, scan.submissions);
        assertNotNull(find(scan.findViewById(android.R.id.content), "Quét lại"));
    }

    @Test public void failedLivenessOverridesEvenAValidEmbedding() throws Exception {
        Scan scan = startCapture();
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, result(true));
        assertEquals(0, scan.submissions);
    }

    @Test public void missingLivenessResultFailsClosed() throws Exception {
        Scan scan = startCapture();
        Intent data = result(false);
        data.removeExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED);
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, data);
        assertEquals(0, scan.submissions);
    }

    @Test public void failedFaceKeepsTicketOnlyWhileAttemptsRemain() throws Exception {
        Scan scan = startCapture();
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, result(false));
        QrScanActivity.Flow flow = new ViewModelProvider(scan).get(QrScanActivity.Flow.class);
        flow.onResult(null, "FACE_NOT_MATCHED", 1);
        assertNotNull(flow.ticket);
        TextView verify = find(scan.findViewById(android.R.id.content), "Xác minh khuôn mặt");
        assertNotNull(verify);
        assertTrue(verify.performClick());
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, result(false));
        assertEquals(2, scan.submissions);
        flow.onResult(null, "FACE_NOT_MATCHED", 0);
        assertNull(flow.ticket);
        assertNull(find(scan.findViewById(android.R.id.content), "Xác minh khuôn mặt"));
    }

    @Test public void missingPhotoCannotFallBackToMatchFlagOrVector() throws Exception {
        Scan scan = startCapture();
        Intent data = result(false);
        data.removeExtra(FaceCaptureActivity.RESULT_FACE_JPEG);
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, data);
        assertEquals(0, scan.submissions);
    }

    @Test public void newAccountCannotUsePendingCapture() throws Exception {
        Scan scan = startCapture();
        login("S2");
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, result(false));
        assertEquals(0, scan.submissions);
        assertEquals("S2", StudentSession.current(context).studentId);
    }

    @Test public void logoutDuringCaptureCannotSubmit() throws Exception {
        Scan scan = startCapture();
        StudentSession.clear();
        scan.onActivityResult(Scan.FACE, Activity.RESULT_OK, result(false));
        assertEquals(0, scan.submissions);
    }

    @Test public void studentCannotDisplayLecturerCode() {
        login("S1");
        assertFalse(QrAttendanceActivity.available(context, "C1"));
        assertTrue(Robolectric.buildActivity(QrAttendanceActivity.class,
                QrAttendanceActivity.intent(context, "C1")).create().get().isFinishing());
    }

    @Test public void lecturerCannotScanAsAStudent() {
        AuthorizedTestSession.start(context);
        prefs.setAuthToken("fixture");
        assertTrue(Robolectric.buildActivity(QrScanActivity.class).create().get().isFinishing());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void rendersLight() throws Exception { render(false); }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void rendersNight() throws Exception { render(true); }

    private void render(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w320dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        AppCompatDelegate.setDefaultNightMode(night ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        Scan scan = scanned();
        assertNotNull(find(scan.findViewById(android.R.id.content), "Cơ sở dữ liệu"));
        assertTrue(find(scan.findViewById(android.R.id.content), "Xác minh khuôn mặt").getMaxLines() > 1);
        save(scan, night, "scan-result");
        QrScanActivity.Flow flow = new ViewModelProvider(scan).get(QrScanActivity.Flow.class);
        flow.success(parsed(201, SUCCESS));
        flow.changed.setValue(true);
        assertNotNull(find(scan.findViewById(android.R.id.content), "08:05"));
        save(scan, night, "success");
        controller.pause().stop().destroy();
        controller = null;
        StudentSession.clear();

        prefs.setServerMode(false);
        AuthorizedTestSession.start(context);
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.createSubject("C1", "Cơ sở dữ liệu", null, db.getAdminIdByEmail(AccessPolicy.email()), null) > 0);
        prefs.setServerMode(true);
        prefs.setAuthToken("fixture");
        assertTrue(Robolectric.buildActivity(QrAttendanceActivity.class,
                QrAttendanceActivity.intent(context, "C1")).create().get().isFinishing());
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name,checkin_password) VALUES ('TEST_QR','QA','1234')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES ('TEST_QR','C1','Enrolled')");
        ActivityController<QrAttendanceActivity> display = Robolectric.buildActivity(QrAttendanceActivity.class,
                QrAttendanceActivity.intent(context, "C1")).create(); // avoid starting the poller
        QrAttendanceActivity lecturer = display.get();
        assertFalse(lecturer.isFinishing());
        lecturer.render(parsed(201, QR));
        save(lecturer, night, "qr");
        View screen = lecturer.findViewById(android.R.id.content);
        assertNotNull(find(screen, "Phạm Nhật Nam"));
        assertTrue(find(screen, "Cơ sở dữ liệu").getMaxLines() >= 2);
        assertTrue(find(screen, "8/32 sinh viên đã điểm danh").getMaxLines() >= 2);
        assertDecodable(screen.findViewWithTag("attendance-qr"));
        display.destroy();
    }

    private static void assertDecodable(View qr) throws Exception {
        assertNotNull(qr);
        int w = qr.getWidth(), h = qr.getHeight();
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        qr.draw(new Canvas(bitmap));
        int[] pixels = new int[w * h];
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
        bitmap.recycle();
        assertEquals(Color.WHITE, pixels[0]);
        BinaryBitmap input = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, pixels)));
        assertEquals(CODE, new QRCodeReader().decode(input).getText());
    }

    static void save(Activity activity, boolean night, String name) throws Exception {
        float density = activity.getResources().getDisplayMetrics().density;
        int w = Math.round(320 * density), h = Math.round(800 * density);
        View screen = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        screen.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        screen.layout(0, 0, w, h);
        // Newly replaced, centered labels need the normal pre-draw scroll adjustment.
        screen.getViewTreeObserver().dispatchOnPreDraw();
        File folder = new File("../artifacts/phase1/huong-a/qr-" + (night ? "toi" : "sang"));
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        screen.draw(new Canvas(bitmap));
        try (FileOutputStream stream = new FileOutputStream(new File(folder, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally {
            bitmap.recycle();
        }
    }
}
