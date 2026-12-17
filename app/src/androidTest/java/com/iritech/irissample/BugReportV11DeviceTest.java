package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import android.view.View;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.material.tabs.TabLayout;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import org.hamcrest.Matcher;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.CoreMatchers.containsString;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class BugReportV11DeviceTest {
    private Context context;
    private DatabaseHelper helper;
    private AndroidSyncPrefs prefs;
    private boolean originalServerMode;
    private String originalServerUrl;
    private String originalAccessToken;
    private String originalEmail;
    private int originalSyncSuppression;
    private String suffix;
    private String email;

    @Before public void startQaSession() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue("Requires the isolated .qa app", context.getPackageName().endsWith(".qa"));
        prefs = new AndroidSyncPrefs(context);
        originalServerMode = prefs.isServerMode();
        originalServerUrl = prefs.getServerUrl();
        originalAccessToken = prefs.getAuthToken();
        originalEmail = AccessPolicy.email();
        prefs.setServerMode(false);
        prefs.setAuthToken("");
        suffix = UUID.randomUUID().toString().substring(0, 8);
        email = "bug-v11-" + suffix + "@example.invalid";
        helper = DatabaseHelper.getInstance(context);
        SQLiteDatabase db = helper.getWritableDatabase();
        try (Cursor cursor = db.rawQuery("SELECT is_suppressed FROM sync_state WHERE id=1", null)) {
            assertTrue(cursor.moveToFirst());
            originalSyncSuppression = cursor.getInt(0);
        }
        db.execSQL("UPDATE sync_state SET is_suppressed=1 WHERE id=1");
        assertTrue(helper.insertSuperAdmin(email, "qa-only-password", "Bug Report QA",
                "28/02/2000", "", "", null, ""));
        AccessPolicy.signIn(email);
    }

    @After public void restoreSession() {
        if (prefs == null) return;
        if (helper != null) {
            helper.getWritableDatabase().execSQL("UPDATE sync_state SET is_suppressed=? WHERE id=1",
                    new Object[]{originalSyncSuppression});
        }
        prefs.setServerUrl(originalServerUrl);
        prefs.setAuthToken(originalAccessToken);
        prefs.setServerMode(originalServerMode);
        if (originalEmail == null) AccessPolicy.signOut();
        else AccessPolicy.signIn(originalEmail);
    }

    @Test public void emptyStudentIdShowsInlineErrorAndValidIdSaves() {
        checkStudentForm(false);
    }

    @Test public void emptyStudentIdShowsInlineErrorInServerMode() {
        checkStudentForm(true);
    }

    private void checkStudentForm(boolean serverMode) {
        prefs.setServerMode(serverMode);
        String validId = "QA" + suffix + "FORM";
        try (ActivityScenario<AddStudentActivity> scenario = ActivityScenario.launch(intent(AddStudentActivity.class))) {
            scenario.onActivity(activity -> {
                EditText studentId = activity.findViewById(R.id.edtStudentId);
                ((EditText) activity.findViewById(R.id.edtStudentName)).setText("Nguyễn Văn An");
                ((EditText) activity.findViewById(R.id.edtCheckinPassword)).setText("123456");
                for (String invalidId : new String[]{"", "   "}) {
                    studentId.setText(invalidId);
                    activity.findViewById(R.id.btnSaveStudent).performClick();
                    assertEquals("Vui lòng nhập mã sinh viên", studentId.getError());
                    assertTrue(studentId.hasFocus());
                }
                if (!serverMode) {
                    studentId.setText(validId);
                    activity.findViewById(R.id.btnSaveStudent).performClick();
                }
            });
            if (serverMode) return;
            long deadline = SystemClock.uptimeMillis() + 15_000;
            while (!studentExists(validId) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100);
            assertTrue("Valid student was not saved", studentExists(validId));
        }
    }

    @Test public void profileKeepsLeapDayAfterSaveAndReopen() throws Exception {
        // Start at the February date from the report, then confirm the date picker selection.
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(intent(ProfileActivity.class))) {
            scenario.onActivity(activity -> {
                activity.findViewById(R.id.buttonEdit).performClick();
                activity.findViewById(R.id.editTextDob).performClick();
            });
            onView(isAssignableFrom(DatePicker.class)).inRoot(isDialog()).perform(new ViewAction() {
                @Override public Matcher<View> getConstraints() { return isAssignableFrom(DatePicker.class); }
                @Override public String getDescription() { return "Select February 29, 2000"; }
                @Override public void perform(UiController controller, View view) {
                    ((DatePicker) view).updateDate(2000, Calendar.FEBRUARY, 29);
                }
            });
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            // Invoke the same save callback used after successful device authentication.
            Method save = ProfileActivity.class.getDeclaredMethod("attemptSave");
            save.setAccessible(true);
            scenario.onActivity(activity -> {
                assertEquals("29/02/2000", text(activity.findViewById(R.id.editTextDob)));
                try {
                    save.invoke(activity);
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
            });
            long deadline = SystemClock.uptimeMillis() + 15_000;
            while (!"29/02/2000".equals(savedDob()) && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(100);
            }
            assertEquals("29/02/2000", savedDob());
        }
        try (ActivityScenario<ProfileActivity> scenario = ActivityScenario.launch(intent(ProfileActivity.class))) {
            scenario.onActivity(activity ->
                    assertEquals("29/02/2000", text(activity.findViewById(R.id.editTextDob))));
        }
    }

    @Test public void demoKeepsFirstCheckinAndReportCountsLegacyDuplicatesOnce() {
        checkDemoAndReport(false);
    }

    @Test public void demoKeepsFirstCheckinAndReportCountsLegacyDuplicatesOnceInServerMode() {
        checkDemoAndReport(true);
    }

    private void checkDemoAndReport(boolean serverMode) {
        // The report requires an active session even for this isolated, seeded database.
        if (serverMode) {
            prefs.setServerUrl("http://127.0.0.1:1/");
            prefs.setAuthToken("qa-session-" + suffix);
        }
        prefs.setServerMode(serverMode);
        String subject = "QA" + suffix;
        String first = subject + "A";
        String second = subject + "B";
        String third = subject + "C";
        String owner = helper.getAdminIdByEmail(email);
        assertTrue(helper.createSubject(subject, "QA " + suffix, "Thứ 7 - 07:00 đến 09:00", owner, owner) != -1);
        SQLiteDatabase db = helper.getWritableDatabase();
        for (String student : new String[]{first, second, third}) {
            db.execSQL("INSERT INTO students(student_id,full_name) VALUES(?,?)", new String[]{student, student});
            db.execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES(?,?)", new String[]{student, subject});
        }
        Date now = new Date();
        TimeZone reportZone = serverMode ? TimeZone.getTimeZone("Asia/Ho_Chi_Minh") : TimeZone.getDefault();
        SimpleDateFormat localDate = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        SimpleDateFormat serverDate = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        localDate.setTimeZone(reportZone);
        serverDate.setTimeZone(reportZone);
        String today = localDate.format(now);
        String isoDay = serverDate.format(now);
        db.execSQL("UPDATE subjects SET semester_start_date=?, semester_end_date=? WHERE subject_id=?",
                new String[]{today, today, subject});
        addCheckin(db, first, subject, isoDay, "07:15");
        addCheckin(db, second, subject, today, "07:16");
        try (ActivityScenario<MockCheckinActivity> scenario = ActivityScenario.launch(intent(MockCheckinActivity.class))) {
            selectDemoSubject(scenario);
            submitDemoTime(third, "24:00");
            assertEquals(2, checkinCount(db, subject));
            submitDemoTime(first, "07:40");
            assertEquals(2, checkinCount(db, subject));
        }

        addCheckin(db, first, subject, today, "07:40");
        Intent report = intent(AttendanceManagementActivity.class).putExtra("subject_id", subject);
        try (ActivityScenario<AttendanceManagementActivity> scenario = ActivityScenario.launch(report)) {
            scenario.onActivity(activity -> {
                activity.findViewById(R.id.btnTabItemView).performClick();
                assertEquals("Số bản ghi điểm danh: 2", text(activity.findViewById(R.id.textRecordCount)));
                assertEquals("• Đúng giờ: 1 SV", text(activity.findViewById(R.id.txtStatRow2)));
                assertEquals("• Đi muộn: 1 SV", text(activity.findViewById(R.id.txtStatRow3)));
                assertEquals("• Vắng mặt: 1 SV", text(activity.findViewById(R.id.txtStatRow4)));
                TabLayout reportTabs = activity.findViewById(R.id.subTabLayout);
                TabLayout statuses = activity.findViewById(R.id.statusTabLayout);
                reportTabs.getTabAt(1).select();
                for (int index = 0; index < 3; index++) {
                    statuses.getTabAt(index).select();
                    assertTrue(text(activity.findViewById(R.id.textViewStats)).endsWith(": 1 sinh viên"));
                }
                reportTabs.getTabAt(0).select();
                TabLayout viewModes = activity.findViewById(R.id.viewModeTabLayout);
                viewModes.getTabAt(1).select();
                assertTrue(text(activity.findViewById(R.id.txtStatRow2)).contains("33%"));
                assertTrue(text(activity.findViewById(R.id.txtStatRow3)).contains("33%"));
                assertTrue(text(activity.findViewById(R.id.txtStatRow4)).contains("33%"));
                assertCsvKeepsFirstCheckin(activity, "writeDayModeCsv");
                assertCsvKeepsFirstCheckin(activity, "writeSemesterModeCsv");
            });
        }
        assertEquals(3, checkinCount(db, subject));
        Calendar previousDay = Calendar.getInstance(reportZone);
        previousDay.setTime(now);
        previousDay.add(Calendar.DAY_OF_MONTH, -1);
        addCheckin(db, third, subject, localDate.format(previousDay.getTime()), "07:10");
        try (ActivityScenario<MockCheckinActivity> scenario = ActivityScenario.launch(intent(MockCheckinActivity.class))) {
            selectDemoSubject(scenario);
            onView(withId(R.id.btnCheckinAll)).perform(click());
            assertEquals(5, checkinCount(db, subject));
            onView(withId(R.id.btnCheckinAll)).perform(click());
            assertEquals(5, checkinCount(db, subject));
        }
    }

    @Test public void resetShowsServerSmtpErrorWithoutOpeningCodeEntry() {
        String serverUrl = InstrumentationRegistry.getArguments().getString("reset_smtp_disabled_url");
        String resetEmail = InstrumentationRegistry.getArguments().getString("reset_smtp_disabled_email");
        Assume.assumeTrue("Requires a QA account on a local Group 1 backend with SMTP disabled",
                serverUrl != null && serverUrl.startsWith("http://127.0.0.1:") && resetEmail != null);
        assertServerResetRequestError(serverUrl, resetEmail,
                "Máy chủ chưa cấu hình gửi email đặt lại mật khẩu.");
    }

    @Test public void resetExplainsWhenTheDockerBackendHasOnlyTheLegacyRoutes() {
        String serverUrl = InstrumentationRegistry.getArguments().getString("reset_legacy_docker_url");
        Assume.assumeTrue("Requires a local QA Docker backend with the legacy routes",
                serverUrl != null && serverUrl.startsWith("http://127.0.0.1:"));
        assertServerResetRequestError(serverUrl, email,
                "Máy chủ đã chọn không hỗ trợ API đặt lại mật khẩu. Hãy kiểm tra địa chỉ trong Cấu hình máy chủ.");
    }

    @Test public void resetDistinguishesConnectionFailureFromTimeout() {
        String disconnectedUrl = InstrumentationRegistry.getArguments().getString("reset_disconnected_url");
        String timeoutUrl = InstrumentationRegistry.getArguments().getString("reset_timeout_url");
        Assume.assumeTrue("Requires a closed loopback port and a delayed local QA HTTP response",
                disconnectedUrl != null && disconnectedUrl.startsWith("http://127.0.0.1:")
                        && timeoutUrl != null && timeoutUrl.startsWith("http://127.0.0.1:"));
        assertServerResetRequestError(disconnectedUrl, email,
                "Không kết nối được máy chủ. Hãy kiểm tra kết nối mạng và thử lại.");
        assertServerResetRequestError(timeoutUrl, email, "Máy chủ phản hồi quá chậm. Vui lòng thử lại.");
    }

    @Test public void liveGroupOneAcceptsResetRequestAndRejectsInvalidToken() {
        String serverUrl = InstrumentationRegistry.getArguments().getString("reset_group1_url");
        Assume.assumeTrue("Requires a reachable Group 1 QA backend", serverUrl != null && serverUrl.startsWith("https://"));
        String unknownEmail = "reset-qa-" + UUID.randomUUID() + "@example.com";
        prefs.setServerMode(true);
        prefs.setServerUrl(serverUrl);
        try (ActivityScenario<ForgotPasswordActivity> scenario = ActivityScenario.launch(intent(ForgotPasswordActivity.class))) {
            scenario.onActivity(activity -> {
                ((EditText) activity.findViewById(R.id.editTextEmail)).setText(unknownEmail);
                activity.findViewById(R.id.buttonSendResetLink).performClick();
            });
            awaitButtonEnabled(scenario, R.id.buttonSendResetLink);
            scenario.onActivity(activity -> {
                assertEquals(text(activity.findViewById(R.id.textViewError)), View.VISIBLE,
                        activity.findViewById(R.id.editTextResetCode).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.progressBar).getVisibility());
            });
        }
        Intent resetIntent = intent(ResetPasswordActivity.class)
                .putExtra("email", unknownEmail).putExtra("token", UUID.randomUUID().toString())
                .putExtra("server_reset", true);
        try (ActivityScenario<ResetPasswordActivity> scenario = ActivityScenario.launch(resetIntent)) {
            scenario.onActivity(activity -> {
                String password = UUID.randomUUID().toString();
                ((EditText) activity.findViewById(R.id.editTextNewPassword)).setText(password);
                ((EditText) activity.findViewById(R.id.editTextConfirmPassword)).setText(password);
                activity.findViewById(R.id.buttonResetPassword).performClick();
            });
            awaitButtonEnabled(scenario, R.id.buttonResetPassword);
            scenario.onActivity(activity -> assertThat(text(activity.findViewById(R.id.textViewError)),
                    containsString("đã hết hạn hoặc đã được sử dụng")));
        }
    }

    @Test public void localResetChangesOnlyTheQaAccountAndConsumesItsToken() {
        PasswordResetHelper reset = new PasswordResetHelper(helper);
        String token = reset.createPasswordResetToken(email);
        assertNotNull(token);
        Intent resetIntent = intent(ResetPasswordActivity.class).putExtra("email", email).putExtra("token", token);
        String newPassword = "qa-only-new-password";
        try (ActivityScenario<ResetPasswordActivity> scenario = ActivityScenario.launch(resetIntent)) {
            scenario.onActivity(activity -> {
                ((EditText) activity.findViewById(R.id.editTextNewPassword)).setText(newPassword);
                ((EditText) activity.findViewById(R.id.editTextConfirmPassword)).setText(newPassword);
                activity.findViewById(R.id.buttonResetPassword).performClick();
            });
        }
        assertTrue(helper.verifyAdminPassword(email, newPassword));
        assertFalse(helper.verifyAdminPassword(email, "qa-only-password"));
        assertFalse(reset.isResetTokenValid(email, token));
    }

    private void assertServerResetRequestError(String serverUrl, String resetEmail, String expectedError) {
        prefs.setServerMode(true);
        prefs.setServerUrl(serverUrl);
        try (ActivityScenario<ForgotPasswordActivity> scenario = ActivityScenario.launch(intent(ForgotPasswordActivity.class))) {
            scenario.onActivity(activity -> {
                ((EditText) activity.findViewById(R.id.editTextEmail)).setText(resetEmail);
                activity.findViewById(R.id.buttonSendResetLink).performClick();
            });
            awaitButtonEnabled(scenario, R.id.buttonSendResetLink);
            scenario.onActivity(activity -> {
                assertEquals(expectedError, text(activity.findViewById(R.id.textViewError)));
                assertEquals(View.GONE, activity.findViewById(R.id.editTextResetCode).getVisibility());
            });
        }
    }

    private static <A extends android.app.Activity> void awaitButtonEnabled(ActivityScenario<A> scenario, int buttonId) {
        long deadline = SystemClock.uptimeMillis() + 25_000;
        boolean[] ready = {false};
        while (!ready[0] && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity(activity -> ready[0] = activity.findViewById(buttonId).isEnabled());
            if (!ready[0]) SystemClock.sleep(100);
        }
        assertTrue("Reset request did not complete", ready[0]);
    }

    private Intent intent(Class<?> activity) {
        return new Intent(context, activity).putExtra("USER_EMAIL", email);
    }

    private void selectDemoSubject(ActivityScenario<MockCheckinActivity> scenario) {
        onView(withText("Tiếp tục")).inRoot(isDialog()).perform(click());
        scenario.onActivity(activity -> {
            android.widget.Spinner subjects = activity.findViewById(R.id.spinnerSubject);
            for (int index = 0; index < subjects.getCount(); index++) {
                if (("QA " + suffix).equals(subjects.getItemAtPosition(index).toString())) {
                    subjects.setSelection(index);
                    return;
                }
            }
            fail("QA subject missing in DEMO");
        });
    }

    private static void submitDemoTime(String student, String time) {
        onData(containsString(student)).inAdapterView(withId(R.id.listViewStudents)).perform(click());
        onView(isAssignableFrom(EditText.class)).inRoot(isDialog()).perform(replaceText(time));
        onView(withText("Điểm danh")).inRoot(isDialog()).perform(click());
    }

    private String savedDob() {
        try (Cursor cursor = helper.getAdminByEmail(email)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_DOB));
        }
    }

    private static String text(TextView view) {
        return view.getText().toString();
    }

    private boolean studentExists(String studentId) {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery("SELECT 1 FROM students WHERE student_id=?",
                new String[]{studentId})) {
            return cursor.moveToFirst();
        }
    }

    private void assertCsvKeepsFirstCheckin(AttendanceManagementActivity activity, String methodName) {
        try {
            File csv = File.createTempFile("attendance-qa-", ".csv", context.getCacheDir());
            Method write = AttendanceManagementActivity.class.getDeclaredMethod(methodName, java.io.OutputStream.class);
            write.setAccessible(true);
            try (FileOutputStream output = new FileOutputStream(csv)) {
                write.invoke(activity, output);
            }
            boolean includesFirst = false;
            try (BufferedReader lines = new BufferedReader(new InputStreamReader(
                    new FileInputStream(csv), StandardCharsets.UTF_8))) {
                String line;
                while ((line = lines.readLine()) != null) {
                    includesFirst |= line.contains("07:15");
                    assertFalse("CSV includes the duplicate check-in", line.contains("07:40"));
                }
            }
            assertTrue("CSV omits the first check-in", includesFirst);
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private static void addCheckin(SQLiteDatabase db, String student, String subject, String date, String time) {
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES(?,?,?,?)",
                new String[]{student, subject, date, time});
    }

    private static int checkinCount(SQLiteDatabase db, String subject) {
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM checkin_history WHERE subject_id=?", new String[]{subject})) {
            assertTrue(cursor.moveToFirst());
            return cursor.getInt(0);
        }
    }
}
