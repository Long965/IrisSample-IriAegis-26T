package com.iritech.irissample;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.data.ServerModeRepository;
import com.iritech.irissample.sync.model.CheckinFaceResponse;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowNetworkCapabilities;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ServerFaceRequestRobolectricTest {
    private static final String STUDENT = "QA_SERVER_FACE";
    private static final String SUBJECT = "QA_SUBJECT";
    private static final String ADMIN = "server-face-admin@example.invalid";
    private static final Gson GSON = new Gson();

    private Application app;
    private AndroidSyncPrefs prefs;
    private FakeRepository repository;
    private ServerFaceRequest request;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        prefs = new AndroidSyncPrefs(app);
        prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:1/");
        prefs.setAuthToken("unit-test-token");
        ConnectivityManager manager = app.getSystemService(ConnectivityManager.class);
        NetworkCapabilities capabilities = ShadowNetworkCapabilities.newInstance();
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(manager).setNetworkCapabilities(manager.getActiveNetwork(), capabilities);
        repository = new FakeRepository(app);
        request = new ServerFaceRequest(app, repository);
    }

    @After public void tearDown() {
        prefs.setServerMode(false);
        prefs.setAuthToken("");
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        app.deleteDatabase("attendance.db");
    }

    @Test public void offlineAndMissingPhotoShortCircuitBeforeRepository() throws Exception {
        File offline = newPhoto();
        ConnectivityManager manager = app.getSystemService(ConnectivityManager.class);
        shadowOf(manager).setNetworkCapabilities(manager.getActiveNetwork(), ShadowNetworkCapabilities.newInstance());
        request.checkIn(STUDENT, SUBJECT, offline);

        assertFeedback(ServerFaceRequest.Phase.ERROR, ServerFaceRequest.OFFLINE);
        assertEquals(0, repository.calls);
        assertFalse(offline.exists());

        NetworkCapabilities capabilities = ShadowNetworkCapabilities.newInstance();
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(manager).setNetworkCapabilities(manager.getActiveNetwork(), capabilities);
        File empty = File.createTempFile("temp_avatar_", ".jpg", app.getCacheDir());
        request.checkIn(STUDENT, SUBJECT, empty);
        assertEquals(ServerFaceRequest.Phase.ERROR, request.state().getValue().phase);
        assertEquals(0, repository.calls);
        assertFalse(empty.exists());
    }

    @Test public void selectedStudentDuplicateKeepsServerReceiptAndConflictsAreNotSuccess() throws Exception {
        request.checkIn(STUDENT, SUBJECT, newPhoto());
        repository.checkin.onSuccess(GSON.fromJson("{\"status\":\"already_exists\",\"created\":false,"
                + "\"checkin\":{\"student_id\":\"" + STUDENT + "\",\"subject_id\":\"" + SUBJECT
                + "\",\"checkin_date\":\"2026-12-07\",\"checkin_time\":\"08:05:14\"}}", CheckinFaceResponse.class));
        idle();
        assertFeedback(ServerFaceRequest.Phase.SUCCESS, ServerFaceRequest.ALREADY);
        assertEquals("07/12/2026", request.state().getValue().checkinDate);
        assertEquals("08:05:14", request.state().getValue().checkinTime);
        request.checkIn(STUDENT, SUBJECT, newPhoto());
        repository.checkin.onSuccess(GSON.fromJson("{\"status\":\"already_exists\",\"created\":false}",
                CheckinFaceResponse.class));
        idle();
        assertFeedback(ServerFaceRequest.Phase.ERROR, ServerFaceRequest.INVALID_RESPONSE);
        for (String code : new String[]{"FACE_NOT_REGISTERED", "NOT_CLASS_TIME", "UNKNOWN"}) {
            request.checkIn(STUDENT, SUBJECT, newPhoto());
            repository.checkin.onError(null, "HTTP_409:" + code);
            idle();
            assertEquals(ServerFaceRequest.Phase.ERROR, request.state().getValue().phase);
            assertFalse(request.state().getValue().message.contains("đã tồn tại"));
        }
    }

    @Test public void checkinRequiresExplicitValidMatchAndUsesOneUuidPerDay() throws Exception {
        File first = newPhoto();
        request.checkIn(STUDENT, SUBJECT, first);
        assertFeedback(ServerFaceRequest.Phase.UPLOADING, null);
        assertSame(first, repository.photo);
        UUID.fromString(repository.uuid);
        String uuid = repository.uuid;
        assertTrue(repository.date.matches("\\d{4}-\\d{2}-\\d{2}"));
        assertTrue(repository.time.matches("\\d{2}:\\d{2}:\\d{2}"));
        File repeated = newPhoto();
        request.checkIn(STUDENT, SUBJECT, repeated);
        assertEquals(1, repository.calls);
        assertFalse(repeated.exists());

        repository.checkin.onSuccess(GSON.fromJson("{\"matched\":false}", CheckinFaceResponse.class));
        idle();
        assertFeedback(ServerFaceRequest.Phase.ERROR, ServerFaceRequest.MISMATCH);
        assertFalse(first.exists());

        for (String body : new String[]{"null", "{}", "{\"matched\":\"true\"}",
                "{\"matched\":true,\"student_id\":\"OTHER\"}"}) {
            request.checkIn(STUDENT, SUBJECT, newPhoto());
            assertEquals(uuid, repository.uuid);
            repository.checkin.onSuccess(GSON.fromJson(body, CheckinFaceResponse.class));
            idle();
            assertFeedback(ServerFaceRequest.Phase.ERROR, ServerFaceRequest.INVALID_RESPONSE);
        }
        request.checkIn(STUDENT, SUBJECT, newPhoto());
        repository.checkin.onSuccess(GSON.fromJson("{\"matched\":true,\"student_id\":\"" + STUDENT + "\"}",
                CheckinFaceResponse.class));
        idle();
        assertFeedback(ServerFaceRequest.Phase.SUCCESS, ServerFaceRequest.CHECKIN_SUCCESS);
    }

    @Test public void legacyServerReceiptIsReadableWithoutChangingItsTimeOrSendingAgain() throws Exception {
        request.checkIn(STUDENT, SUBJECT, newPhoto());
        repository.checkin.onSuccess(GSON.fromJson("{\"status\":\"already_exists\",\"created\":false,"
                + "\"checkin\":{\"student_id\":\"" + STUDENT + "\",\"subject_id\":\"" + SUBJECT
                + "\",\"checkin_date\":\"28/12/2026\",\"checkin_time\":\"08:05:14\"}}", CheckinFaceResponse.class));
        idle();
        assertFeedback(ServerFaceRequest.Phase.SUCCESS, ServerFaceRequest.ALREADY);
        assertEquals("28/12/2026", request.state().getValue().checkinDate);
        assertEquals("08:05:14", request.state().getValue().checkinTime);
        assertEquals(1, repository.calls);
    }

    @Test public void identifiedReceiptAcceptsBothFormatsAndRejectsImpossibleDays() {
        JsonObject response = new JsonObject();
        response.addProperty("subject_id", SUBJECT); response.addProperty("student_id", STUDENT);
        response.addProperty("status", "created"); response.addProperty("created", true);
        response.addProperty("already_checked_in", false); response.addProperty("checkin_time", "08:05:14");
        for (String date : new String[]{"28/12/2026", "2026-12-28"}) {
            response.addProperty("checkin_date", date);
            ServerFaceRequest.State receipt = ServerFaceRequest.identified(response, SUBJECT);
            assertNotNull(receipt); assertEquals("28/12/2026", receipt.checkinDate);
            assertEquals("08:05:14", receipt.checkinTime);
        }
        response.addProperty("checkin_time", "08:05");
        assertNotNull(ServerFaceRequest.identified(response, SUBJECT));
        for (String date : new String[]{"2026-02-31", "29/02/2027", "", "2026-12-28T08:05:14"}) {
            response.addProperty("checkin_date", date);
            assertNull(ServerFaceRequest.identified(response, SUBJECT));
        }
    }

    @Test public void invalidDatedReceiptCannotFallBackToLegacyMatchedOnlySuccess() throws Exception {
        for (String date : new String[]{"2027-02-29", "31/02/2026", ""}) {
            request.checkIn(STUDENT, SUBJECT, newPhoto());
            JsonObject data = new JsonObject(); data.addProperty("matched", true); data.addProperty("checkin_date", date);
            repository.checkin.onSuccess(GSON.fromJson(data, CheckinFaceResponse.class));
            idle(); assertFeedback(ServerFaceRequest.Phase.ERROR, ServerFaceRequest.INVALID_RESPONSE);
        }
    }

    @Test public void serverBusyMismatchAndTimeoutHaveDistinctFeedback() throws Exception {
        request.checkIn(STUDENT, SUBJECT, newPhoto());
        repository.checkin.onError("raw service response", "HTTP_422");
        idle();
        assertFeedback(ServerFaceRequest.Phase.ERROR, ServerFaceRequest.MISMATCH);

        request.checkIn(STUDENT, SUBJECT, newPhoto());
        repository.checkin.onError("raw service response", "HTTP_503");
        idle();
        assertFeedback(ServerFaceRequest.Phase.ERROR, ServerFaceRequest.SERVER_BUSY);

        request.checkIn(STUDENT, SUBJECT, newPhoto());
        repository.checkin.onError("internal socket information", "NETWORK_ERROR");
        idle();
        assertEquals(3, repository.calls);
        assertEquals(ServerFaceRequest.Phase.ERROR, request.state().getValue().phase);
        assertFalse(request.state().getValue().message.contains("internal socket"));
    }

    @Test public void attendanceUploadsWithoutLocalReferenceAndNeverInsertsAnOnlineResult() throws Exception {
        DatabaseHelper db = signedInDatabase();
        ContentValues enrollment = new ContentValues();
        enrollment.put(DatabaseHelper.COL_STUDENT_ID, STUDENT);
        enrollment.put(DatabaseHelper.COL_SUBJECT_ID, SUBJECT);
        enrollment.put(DatabaseHelper.COL_ENROLLMENT_STATUS, "Enrolled");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_ENROLLMENTS, null, enrollment);
        Intent intent = new Intent(app, StudentListActivity.class)
                .putExtra("subject_id", SUBJECT).putExtra("USER_EMAIL", ADMIN);
        try (ActivityController<StudentListActivity> controller =
                     Robolectric.buildActivity(StudentListActivity.class, intent)) {
            installRequestModel(controller.get());
            controller.setup();
            StudentListActivity screen = controller.get();
            assertFalse(screen.isFinishing());
            assertFalse(FaceReferenceGuard.hasReferenceFace(screen, db, STUDENT));
            screen.adapter.getView(0, null, screen.listViewStudents).findViewById(R.id.layoutRoot).performClick();
            Button identify = screen.findViewById(R.id.btnIdentify);
            identify.performClick();
            idle();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            // The pending-face lookup posts its result back to the main looper.
            for (int i = 0; dialog == null && i < 500; i++) {
                Thread.sleep(10);
                idle();
                dialog = ShadowAlertDialog.getLatestAlertDialog();
            }
            assertNotNull(dialog);
            assertEquals("Nhập mật khẩu", shadowOf(dialog).getTitle().toString());
            ViewGroup frame = dialog.findViewById(android.R.id.custom);
            ViewGroup passwordForm = (ViewGroup) frame.getChildAt(0);
            ((EditText) passwordForm.getChildAt(0)).setText("1234");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Field worker = CheckinAuthentication.class.getDeclaredField("WORKER");
            worker.setAccessible(true);
            ((ExecutorService) worker.get(null)).submit(() -> {}).get(30, TimeUnit.SECONDS);
            idle();

            org.robolectric.shadows.ShadowActivity.IntentForResult camera =
                    shadowOf(screen).getNextStartedActivityForResult();
            assertNotNull(camera);
            assertTrue(camera.intent.getBooleanExtra(FaceCaptureActivity.EXTRA_PHOTO_ONLY, false));
            File photo = newPhoto();
            screen.onActivityResult(camera.requestCode, android.app.Activity.RESULT_OK,
                    new Intent().putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, STUDENT)
                            .putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH, photo.getAbsolutePath()));
            assertFalse(identify.isEnabled());
            assertEquals(1, repository.calls);
            assertEquals(photo, repository.photo);
            repository.checkin.onSuccess(GSON.fromJson("{\"matched\":true}", CheckinFaceResponse.class));
            idle();
            assertTrue(identify.isEnabled());
            assertEquals(0, countRows(db, DatabaseHelper.TABLE_CHECKIN_HISTORY));
        }
    }

    @Test public void automaticCheckinRequiresLivePhotoWithoutPickingAStudent() throws Exception {
        try (ActivityController<StudentListActivity> controller = attendanceController()) {
            StudentListActivity screen = controller.get();
            screen.findViewById(R.id.btnIdentify).performClick();
            idle();
            org.robolectric.shadows.ShadowActivity.IntentForResult camera =
                    shadowOf(screen).getNextStartedActivityForResult();
            assertNotNull(camera);
            assertNull(camera.intent.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID));
            assertTrue(camera.intent.getBooleanExtra(FaceCaptureActivity.EXTRA_REQUIRE_LIVENESS, false));
            File photo = newPhoto();
            screen.onActivityResult(camera.requestCode, android.app.Activity.RESULT_OK,
                    new Intent().putExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, false)
                            .putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH, photo.getAbsolutePath()));
            assertNotNull(repository.auto);
            assertEquals(photo, repository.photo);
            repository.auto.onError(null, "HTTP_422:BLURRY");
            idle();
            assertFalse(photo.exists());
        }
    }

    @Test public void failedLivenessWithoutPhotoShowsLivenessFeedbackAndAllowsRetry() throws Exception {
        try (ActivityController<StudentListActivity> controller = attendanceController()) {
            StudentListActivity screen = controller.get();
            setPendingStudent(screen);
            screen.onActivityResult(1003, android.app.Activity.RESULT_OK,
                    new Intent().putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, STUDENT)
                            .putExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, true));
            idle();

            TextView feedback = screen.findViewById(com.google.android.material.R.id.snackbar_text);
            assertNotNull(feedback);
            assertTrue(feedback.getText().toString().contains("Xác thực người thật thất bại"));
            assertEquals(0, repository.calls);
            assertEquals(ServerFaceRequest.Phase.IDLE, request.state().getValue().phase);
            assertTrue(screen.findViewById(R.id.btnIdentify).isEnabled());
            Field pending = StudentListActivity.class.getDeclaredField("pendingOnlineStudentId");
            pending.setAccessible(true);
            assertNull(pending.get(screen));
        }
    }

    @Test public void failedLivenessRejectsEvenAnAttachedPhotoAndDeletesIt() throws Exception {
        try (ActivityController<StudentListActivity> controller = attendanceController()) {
            StudentListActivity screen = controller.get();
            setPendingStudent(screen);
            File photo = newPhoto();
            screen.onActivityResult(1003, android.app.Activity.RESULT_OK,
                    new Intent().putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, STUDENT)
                            .putExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, true)
                            .putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH, photo.getAbsolutePath()));
            idle();

            assertEquals(0, repository.calls);
            assertFalse(photo.exists());
            assertTrue(screen.findViewById(R.id.btnIdentify).isEnabled());
        }
    }

    @Test public void onlineSuccessShowsLocalStyleReceiptForUploadedStudentAndTime() throws Exception {
        try (ActivityController<StudentListActivity> controller = attendanceController()) {
            StudentListActivity screen = controller.get();
            setPendingStudent(screen);
            screen.onActivityResult(1003, android.app.Activity.RESULT_OK,
                    new Intent().putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, STUDENT)
                            .putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH, newPhoto().getAbsolutePath()));
            assertEquals(1, repository.calls);
            // The user may select a different row while the server is replying.
            Field selected = StudentListActivity.class.getDeclaredField("selectedStudentId");
            selected.setAccessible(true);
            selected.set(screen, "ANOTHER_STUDENT");
            repository.checkin.onSuccess(GSON.fromJson("{\"matched\":true}", CheckinFaceResponse.class));
            idle();

            Dialog receipt = ShadowDialog.getLatestDialog();
            assertTrue(receipt instanceof BestImageDialog);
            assertTrue(receipt.isShowing());
            String[] date = repository.date.split("-");
            assertEquals("Điểm danh thành công!\n\nSinh viên: Sinh viên có sẵn\nThời gian: "
                            + repository.time + "\nNgày: " + date[2] + "/" + date[1] + "/" + date[0],
                    ((TextView) receipt.findViewById(R.id.tv_result_msg)).getText().toString());
            assertEquals(0, countRows(screen.dbHelper, DatabaseHelper.TABLE_CHECKIN_HISTORY));
            assertEquals(ServerFaceRequest.Phase.IDLE, request.state().getValue().phase);
            receipt.findViewById(R.id.bt_ok).performClick();
            assertFalse(receipt.isShowing());
        }
    }

    @Test public void registrationSendsHashedPasswordAndShowsServerReason() throws Exception {
        String[][] cases = {
                {"422", "VALIDATION_ERROR", "\"message\":\"checkin_password phải là hash hợp lệ.\"",
                        "checkin_password phải là hash hợp lệ."},
                {"409", "FACE_ALREADY_REGISTERED", "\"details\":{\"student_id\":\"SV001\"}",
                        "Khuôn mặt này đã được đăng ký cho sinh viên khác (mã SV001)."},
                {"422", "SUBJECT_REQUIRED", "\"message\":\"subject required\"",
                        "Máy chủ yêu cầu môn học. Hãy chọn môn học rồi thử lại."},
                {"422", "SOMETHING_NEW", "\"message\":\"internal\"", "Dữ liệu đăng ký không hợp lệ."}};
        for (String[] expected : cases) {
            try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                server.setSoTimeout(30_000);
                prefs.setServerUrl("http://127.0.0.1:" + server.getLocalPort() + "/");
                ServerFaceRequest real = new ServerFaceRequest(app, new ServerModeRepository(app));
                File photo = newPhoto();
                real.register("QA_NEW", "QA", "", "", SUBJECT, "1234", photo);

                String body = "{\"error\":{\"code\":\"" + expected[1] + "\"," + expected[2] + "}}";
                String sent = answerOnce(server, expected[0], body);
                long deadline = System.currentTimeMillis() + 10_000;
                while (real.isUploading() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20);
                    idle();
                }

                assertEquals(expected[3], real.state().getValue().message);
                assertTrue(sent.contains("name=\"subject_id\""));
                Matcher hash = Pattern.compile("\\$checkin\\$1\\$[0-9]+\\$[0-9a-f]{32}\\$[0-9a-f]{64}").matcher(sent);
                assertTrue(hash.find());
                assertTrue(CheckinCredential.verify("1234", hash.group()));
                FacePhotoFiles.deleteTemp(photo.getPath());
            } finally {
                SyncApiFactory.clearCache();
            }
        }
    }

    private static String answerOnce(ServerSocket server, String status, String json) throws Exception {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(30_000);
            InputStream in = socket.getInputStream();
            StringBuilder head = new StringBuilder();
            while (head.indexOf("\r\n\r\n") < 0) {
                int next = in.read();
                assertTrue(next >= 0);
                head.append((char) next);
            }
            Matcher length = Pattern.compile("(?i)content-length: (\\d+)").matcher(head);
            assertTrue(length.find());
            byte[] body = new byte[Integer.parseInt(length.group(1))];
            new DataInputStream(in).readFully(body);
            byte[] reply = json.getBytes(StandardCharsets.UTF_8);
            OutputStream out = socket.getOutputStream();
            out.write(("HTTP/1.1 " + status + " Error\r\nContent-Type: application/json\r\nContent-Length: "
                    + reply.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(reply);
            out.flush();
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private ActivityController<StudentListActivity> attendanceController() {
        DatabaseHelper db = signedInDatabase();
        ContentValues enrollment = new ContentValues();
        enrollment.put(DatabaseHelper.COL_STUDENT_ID, STUDENT);
        enrollment.put(DatabaseHelper.COL_SUBJECT_ID, SUBJECT);
        enrollment.put(DatabaseHelper.COL_ENROLLMENT_STATUS, "Enrolled");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_ENROLLMENTS, null, enrollment);
        ActivityController<StudentListActivity> controller = Robolectric.buildActivity(StudentListActivity.class,
                new Intent(app, StudentListActivity.class).putExtra("subject_id", SUBJECT).putExtra("USER_EMAIL", ADMIN));
        installRequestModel(controller.get());
        return controller.setup();
    }

    private void setPendingStudent(StudentListActivity screen) throws Exception {
        Field pending = StudentListActivity.class.getDeclaredField("pendingOnlineStudentId");
        pending.setAccessible(true);
        pending.set(screen, STUDENT);
    }

    @Test public void registrationKeepsFormAndExistingRowsOnErrorsAndRetries() throws Exception {
        DatabaseHelper db = signedInDatabase();
        try (ActivityController<AddStudentActivity> controller = registrationController()) {
            AddStudentActivity screen = controller.get();
            EditText studentId = screen.findViewById(R.id.edtStudentId);
            Button save = screen.findViewById(R.id.btnSaveStudent);
            File photo = completeRegistrationForm(screen, "QA_NEW_STUDENT");

            for (String error : new String[]{"HTTP_400", "HTTP_409", "HTTP_422", "NETWORK_ERROR"}) {
                save.performClick();
                assertFalse(save.isEnabled());
                assertEquals(photo, repository.photo);
                assertEquals("1234", repository.password);
                assertEquals(SUBJECT, repository.subject);
                repository.registration.onError("raw service response", error);
                idle();
                assertTrue(save.isEnabled());
                assertTrue(photo.exists());
                assertEquals("QA_NEW_STUDENT", studentId.getText().toString());
                assertEquals("Nguyễn Văn A", ((EditText) screen.findViewById(R.id.edtStudentName)).getText().toString());
                assertFalse(screen.isFinishing());
                assertEquals(1, countRows(db, DatabaseHelper.TABLE_STUDENTS));
            }
            save.performClick();
            repository.registration.onSuccess(new JsonObject());
            idle();
            assertFalse(screen.isFinishing());
            assertEquals(1, countRows(db, DatabaseHelper.TABLE_STUDENTS));
            save.performClick();
            JsonObject response = new JsonObject();
            response.addProperty("student_id", "QA_NEW_STUDENT");
            repository.registration.onSuccess(response);
            idle();
            assertTrue(screen.isFinishing());
            assertEquals(android.app.Activity.RESULT_OK, shadowOf(screen).getResultCode());
            assertFalse(photo.exists());
            assertEquals(1, countRows(db, DatabaseHelper.TABLE_STUDENTS));
        }
    }

    @Test public void registrationFromGlobalListRequiresASubject() throws Exception {
        signedInDatabase();
        try (ActivityController<AddStudentActivity> controller = registrationController()) {
            AddStudentActivity screen = controller.get();
            completeRegistrationForm(screen, "QA_NO_SUBJECT");
            Spinner subjects = screen.findViewById(R.id.spinnerStudentSubject);
            assertEquals(View.VISIBLE, screen.findViewById(R.id.groupStudentSubject).getVisibility());
            assertEquals(2, subjects.getCount());
            subjects.setSelection(0);
            idle();
            screen.findViewById(R.id.btnSaveStudent).performClick();
            idle();

            assertEquals(0, repository.calls);
            TextView feedback = screen.findViewById(com.google.android.material.R.id.snackbar_text);
            assertEquals("Vui lòng chọn môn học", feedback.getText().toString());
        }
    }

    @Test public void teacherPicksOnlyOwnSubjectBeforeCameraAndSave() throws Exception {
        DatabaseHelper db = signedInDatabase();
        ContentValues role = new ContentValues();
        role.put(DatabaseHelper.COL_ADMIN_ROLE, "ADMIN");
        db.getWritableDatabase().update(DatabaseHelper.TABLE_ADMIN, role, null, null);
        ContentValues other = new ContentValues();
        other.put(DatabaseHelper.COL_SUBJECT_ID, "QA_OTHER");
        other.put(DatabaseHelper.COL_SUBJECT_NAME, "Other teacher");
        other.put(DatabaseHelper.COL_TIME_SLOT, "Thứ 3 - 07:00 đến 09:00");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_SUBJECTS, null, other);
        ContentValues owner = new ContentValues();
        owner.put(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID, db.getAdminIdByEmail(ADMIN));
        db.getWritableDatabase().update(DatabaseHelper.TABLE_SUBJECTS, owner,
                DatabaseHelper.COL_SUBJECT_ID + "=?", new String[]{SUBJECT});

        try (ActivityController<AddStudentActivity> controller = registrationController()) {
            AddStudentActivity screen = controller.get();
            assertEquals(2, ((Spinner) screen.findViewById(R.id.spinnerStudentSubject)).getCount());
            screen.findViewById(R.id.cardAvatar).performClick();
            android.widget.ListView choices = ShadowAlertDialog.getLatestAlertDialog().getListView();
            choices.performItemClick(choices.getChildAt(0), 0, choices.getItemIdAtPosition(0));
            assertNull(shadowOf(screen).getNextStartedActivityForResult());

            completeRegistrationForm(screen, "QA_TEACHER_STUDENT");
            screen.findViewById(R.id.btnSaveStudent).performClick();
            assertEquals(1, repository.calls);
            assertEquals(SUBJECT, repository.subject);
        }
    }

    @Test public void rotationRetainsUploadAndDestroyCleansFileAfterCallback() throws Exception {
        signedInDatabase();
        try (ActivityController<AddStudentActivity> controller = registrationController()) {
            AddStudentActivity original = controller.get();
            File photo = completeRegistrationForm(original, "QA_ROTATED_STUDENT");
            original.findViewById(R.id.btnSaveStudent).performClick();
            controller.recreate();
            AddStudentActivity recreated = controller.get();
            assertFalse(recreated.findViewById(R.id.btnSaveStudent).isEnabled());
            assertTrue(photo.exists());
            assertEquals(1, repository.calls);

            recreated.finish();
            controller.pause().stop().destroy();
            assertTrue(photo.exists());
            repository.registration.onError("timeout", "NETWORK_ERROR");
            idle();
            assertFalse(photo.exists());
            assertFeedback(ServerFaceRequest.Phase.UPLOADING, null);
        }
    }

    private ActivityController<AddStudentActivity> registrationController() {
        ActivityController<AddStudentActivity> controller =
                Robolectric.buildActivity(AddStudentActivity.class, new Intent(app, AddStudentActivity.class));
        installRequestModel(controller.get());
        return controller.setup();
    }

    private void installRequestModel(AppCompatActivity activity) {
        new ViewModelProvider(activity, new ViewModelProvider.Factory() {
            @Override public <T extends ViewModel> T create(Class<T> type) {
                return type.cast(request);
            }
        }).get(ServerFaceRequest.class);
    }

    private File completeRegistrationForm(AddStudentActivity screen, String id) throws Exception {
        ((EditText) screen.findViewById(R.id.edtStudentId)).setText(id);
        ((EditText) screen.findViewById(R.id.edtStudentName)).setText("Nguyễn Văn A");
        ((EditText) screen.findViewById(R.id.edtCheckinPassword)).setText("1234");
        ((Spinner) screen.findViewById(R.id.spinnerStudentSubject)).setSelection(1);
        idle();
        screen.findViewById(R.id.cardAvatar).performClick();
        android.widget.ListView choices = ShadowAlertDialog.getLatestAlertDialog().getListView();
        choices.performItemClick(choices.getChildAt(0), 0, choices.getItemIdAtPosition(0));
        org.robolectric.shadows.ShadowActivity.IntentForResult camera = shadowOf(screen).getNextStartedActivityForResult();
        assertTrue(camera.intent.getBooleanExtra(FaceCaptureActivity.EXTRA_PHOTO_ONLY, false));
        File photo = newPhoto();
        screen.onActivityResult(camera.requestCode, android.app.Activity.RESULT_OK,
                new Intent().putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH, photo.getAbsolutePath()));
        return photo;
    }

    private DatabaseHelper signedInDatabase() {
        DatabaseHelper.resetInstance();
        app.deleteDatabase("attendance.db");
        DatabaseHelper db = DatabaseHelper.getInstance(app);
        // Seed a server-owned account without exercising unsigned local bootstrap.
        db.applyRemote(() -> db.getWritableDatabase().execSQL(
                "INSERT INTO admin(admin_id,email,password,full_name,role,uuid) VALUES(?,?,?,?,?,?)",
                new Object[]{"qa-server-admin", ADMIN, PasswordHash.create("test-only-password"),
                        "QA Admin", "SUPER_ADMIN", "qa-server-admin-uuid"}));
        ContentValues subject = new ContentValues();
        subject.put(DatabaseHelper.COL_SUBJECT_ID, SUBJECT);
        subject.put(DatabaseHelper.COL_SUBJECT_NAME, "QA Subject");
        subject.put(DatabaseHelper.COL_TIME_SLOT, "Thứ 2 - 07:00 đến 09:00");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_SUBJECTS, null, subject);
        ContentValues student = new ContentValues();
        student.put(DatabaseHelper.COL_STUDENT_ID, STUDENT);
        student.put(DatabaseHelper.COL_FULL_NAME, "Sinh viên có sẵn");
        student.put(DatabaseHelper.COL_CHECKIN_PASSWORD, "1234");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_STUDENTS, null, student);
        AccessPolicy.signIn(ADMIN);
        return db;
    }

    private int countRows(DatabaseHelper db, String table) {
        try (Cursor rows = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            assertTrue(rows.moveToFirst());
            return rows.getInt(0);
        }
    }

    private File newPhoto() throws Exception {
        File photo = File.createTempFile("temp_avatar_", ".jpg", app.getCacheDir());
        try (FileOutputStream out = new FileOutputStream(photo)) {
            out.write(new byte[]{1, 2, 3});
        }
        return photo;
    }

    private void assertFeedback(ServerFaceRequest.Phase phase, String message) {
        assertEquals(phase, request.state().getValue().phase);
        assertEquals(message, request.state().getValue().message);
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class FakeRepository extends ServerModeRepository {
        int calls;
        File photo;
        String uuid, time, date, password, subject;
        ApiCallback<CheckinFaceResponse> checkin;
        ApiCallback<JsonObject> registration;
        ApiCallback<JsonObject> auto;
        @Override public void identifyFace(String subject, File photo, ApiCallback<JsonObject> callback) {
            assertEquals(SUBJECT, subject);
            this.photo = photo;
            auto = callback;
        }

        FakeRepository(Application app) { super(app); }

        @Override public void checkinFaceOnline(String id, String subject, String time, String date,
                                                String uuid, File photo, ApiCallback<CheckinFaceResponse> callback) {
            calls++;
            this.photo = photo;
            this.uuid = uuid;
            this.time = time;
            this.date = date;
            checkin = callback;
        }

        @Override public void registerStudentOnline(String id, String name, String email, String phone,
                                                    String subject, String password, String dob, File photo, ApiCallback<JsonObject> callback) {
            calls++;
            this.subject = subject;
            this.photo = photo;
            this.password = password;
            registration = callback;
        }
    }
}
