package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcel;
import android.view.WindowManager;
import android.widget.TextView;

import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, application = android.app.Application.class)
public class ClassAccountsRobolectricTest {
    private Context context;
    private AndroidSyncPrefs prefs;

    public static class Screen extends ClassAccountsActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_StudentDetail);
            super.onCreate(state);
        }
        @Override void load() { /* Synthetic JSON only. */ }
    }

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        AuthorizedTestSession.start(context);
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.createSubject("C1", "Tin học", null, db.getAdminIdByEmail(AccessPolicy.email()), null) > 0);
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:5000/");
        prefs.setServerAccountId("policy-fixture");
        prefs.setScopeSignature("fixture-scope");
        prefs.setAuthToken("synthetic-access");
    }

    @After public void cleanup() {
        AccessPolicy.signOut();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
    }

    private ActivityController<Screen> screen() {
        Intent intent = TermApi.intent(context, "C1", true).setClass(context, Screen.class);
        return Robolectric.buildActivity(Screen.class, intent);
    }

    @Test public void noAccountCreationWhenClassEmptyOrAlreadyProvisioned() throws Exception {
        ActivityController<Screen> controller = screen().setup();
        Screen activity = controller.get();
        try {
            for (int count : new int[]{0, 2}) {
                activity.render(new JSONObject().put("total", count).put("with_account", count)
                        .put("missing", new JSONArray()), false);
                java.util.ArrayList<android.view.View> found = new java.util.ArrayList<>();
                android.view.View root = activity.findViewById(android.R.id.content);
                root.findViewsWithText(found, activity.getString(count == 0
                        ? R.string.student_class_no_missing : R.string.student_class_complete),
                        android.view.View.FIND_VIEWS_WITH_TEXT);
                assertFalse(found.isEmpty());
                found.clear();
                root.findViewsWithText(found, "Tạo 0 tài khoản", android.view.View.FIND_VIEWS_WITH_TEXT);
                assertTrue(found.isEmpty());
            }
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test public void offlineModeIsDenied() {
        prefs.setServerMode(false);
        ActivityController<Screen> controller = screen().create();
        assertTrue(controller.get().isFinishing());
        controller.destroy();
    }

    @Test public void resultIsSecureAndAbsentFromSavedState() throws Exception {
        ActivityController<Screen> controller = screen().setup();
        Screen activity = controller.get();
        assertFalse(activity.isFinishing());
        String marker = "TEST_ONLY_X";
        JSONObject item = new JSONObject().put("student_id", "S1").put("full_name", "An")
                .put("email", "an@example.invalid").put("temporary_password", marker);
        activity.render(new JSONObject().put("created", new JSONArray().put(item)).put("skipped", new JSONArray()), true);
        TextView hint = activity.findViewById(R.id.studentRowHint);
        assertTrue(hint.getText().toString().contains(marker));
        assertFalse(hint.isSaveEnabled());
        assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
        Bundle saved = new Bundle();
        controller.pause().saveInstanceState(saved).stop().destroy();
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(saved);
            byte[] bytes = parcel.marshall();
            assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains(marker));
            assertFalse(new String(bytes, StandardCharsets.UTF_16LE).contains(marker));
        } finally {
            parcel.recycle();
        }
        ActivityController<Screen> restored = screen().create(saved).start().restoreInstanceState(saved).resume();
        assertNull(restored.get().findViewById(R.id.studentRowHint));
        restored.pause().stop().destroy();
    }

    @Test public void csvHasBomQuotesAndNeutralizesFormulasInEveryColumn() throws Exception {
        JSONObject item = new JSONObject().put("student_id", "=1+1").put("full_name", "\tAn, \"B\"")
                .put("email", " +test@example.invalid").put("temporary_password", "@demo");
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        ClassAccountsActivity.writeCsv(stream, new JSONArray().put(item));
        String text = stream.toString("UTF-8");
        assertEquals("\uFEFFstudent_id,full_name,email,temporary_password\r\n"
                + "'=1+1,\"'\tAn, \"\"B\"\"\",' +test@example.invalid,'@demo\r\n", text);
    }

    @Test public void includesOnlyEligibleStudentsAndCapsExplicitSubset() throws Exception {
        JSONArray missing = new JSONArray()
                .put(new JSONObject().put("student_id", "absent").put("problem", "NO_EMAIL"))
                .put(new JSONObject().put("student_id", "taken").put("problem", "EMAIL_TAKEN"));
        for (int i = 0; i < 201; i++)
            missing.put(new JSONObject().put("student_id", "S" + i).put("problem", JSONObject.NULL));
        JSONArray ids = ClassAccountsActivity.eligible(missing);
        assertEquals(200, ids.length());
        assertEquals("S0", ids.getString(0));
        assertEquals("S199", ids.getString(199));
        assertTrue(ClassAccountsActivity.reason("NO_EMAIL").contains("chưa có email"));
        assertTrue(ClassAccountsActivity.reason("EMAIL_TAKEN").contains("trùng"));
        assertTrue(ClassAccountsActivity.reason("ALREADY_HAS_ACCOUNT").contains("đã có tài khoản"));
        assertFalse(ClassAccountsActivity.reason("untrusted").contains("untrusted"));
        assertTrue(ClassAccountsActivity.reason("FORBIDDEN").contains("quyền"));
        assertTrue(ClassAccountsActivity.reason("PROVISION_FAILED").contains("tải lại"));
        assertFalse(ClassAccountsActivity.reason(null).isEmpty());
    }

    @Test public void lecturerIsDeniedClassAccountsInServerMode() {
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertAdmin("lecturer@example.invalid", "test-password", "GV", "", "", "", null, "", "GV1"));
        String lecturerId = db.getAdminIdByEmail("lecturer@example.invalid");
        assertTrue(db.createSubject("C2", "Toán", null, lecturerId, lecturerId) > 0);
        AccessPolicy.signIn("lecturer@example.invalid");
        assertTrue(QrAttendanceActivity.available(context, "C2"));
        assertTrue(TermApi.allowed(context, "C2", false));
        assertFalse(TermApi.allowed(context, "C2", true));
        Intent intent = TermApi.intent(context, "C2", true).setClass(context, Screen.class);
        ActivityController<Screen> controller = Robolectric.buildActivity(Screen.class, intent).create();
        assertTrue(controller.get().isFinishing());
        controller.destroy();
    }

    @Test public void nullJsonFieldsDuplicatesAndNotFoundMessagesAreHandledCleanly() throws Exception {
        JSONObject created = new JSONObject().put("student_id", "S1").put("full_name", JSONObject.NULL)
                .put("email", "an@example.invalid").put("temporary_password", "PASS123456");
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        ClassAccountsActivity.writeCsv(stream, new JSONArray().put(created));
        assertEquals("\uFEFFstudent_id,full_name,email,temporary_password\r\n"
                + "S1,,an@example.invalid,PASS123456\r\n", stream.toString("UTF-8"));

        ActivityController<Screen> controller = screen().setup();
        Screen activity = controller.get();
        activity.render(new JSONObject().put("created", new JSONArray().put(created)).put("skipped", new JSONArray()), true);
        TextView title = activity.findViewById(R.id.studentRowTitle);
        assertEquals("S1", title.getText().toString());
        assertFalse(title.isSaveEnabled());
        controller.pause().stop().destroy();

        JSONArray missing = new JSONArray()
                .put(new JSONObject().put("student_id", JSONObject.NULL).put("problem", JSONObject.NULL))
                .put(new JSONObject().put("student_id", "S1").put("problem", JSONObject.NULL))
                .put(new JSONObject().put("student_id", "S1").put("problem", JSONObject.NULL));
        JSONArray ids = ClassAccountsActivity.eligible(missing);
        assertEquals(1, ids.length());
        assertEquals("S1", ids.getString(0));

        assertTrue(TermApi.message("NOT_FOUND").contains("Không tìm thấy môn học"));
        assertTrue(TermApi.message("REQUEST_NOT_FOUND").contains("hết hạn"));
    }
}
