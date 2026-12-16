package com.iritech.irissample;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.Assert.*;

/** QA retest: MOD02-FUNCT-NEW-001/002, MOD04-FUNCT-064/065. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class QaRetestMod02Mod04RobolectricTest {
    private static final String SUPER = "super_qa@example.invalid";
    private static final String TEACHER = "teacher_qa@example.invalid";

    @Before public void setup() {
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(RuntimeEnvironment.getApplication());
        DatabaseHelper db = db();
        db.insertSuperAdmin(SUPER, "qa-password", "QA", "", "", "Nam", null, "");
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertAdmin(TEACHER, "qa-password", "GV", "", "", "Nam", null, "", "GV001"));
        AccessPolicy.signIn(SUPER);
    }

    @After public void cleanup() {
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private static DatabaseHelper db() {
        return DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true);
        return field.get(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true);
        field.set(target, value);
    }

    private static void call(Object target, String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name); method.setAccessible(true);
        method.invoke(target);
    }

    @Test public void superAdminCanUnlockProfileFieldsButNotEmail() throws Exception {
        ProfileActivity activity = Robolectric.buildActivity(ProfileActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER)).create().get();
        Button edit = activity.findViewById(R.id.buttonEdit);
        assertEquals("Chỉnh sửa thông tin", edit.getText().toString());
        assertFalse(activity.findViewById(R.id.editTextFullName).isEnabled());

        edit.performClick();

        for (int id : new int[]{R.id.editTextFullName, R.id.editTextPhone, R.id.editTextDob,
                R.id.spinnerGender, R.id.editTextDescription}) {
            assertTrue(activity.findViewById(id).isEnabled());
        }
        assertFalse(activity.findViewById(R.id.editTextEmail).isEnabled());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.layoutActionButtons).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.buttonSave).getVisibility());
    }

    @Test public void adminEmailStaysReadOnlyWhileEditing() throws Exception {
        AdminDetailActivity activity = Robolectric.buildActivity(AdminDetailActivity.class,
                new Intent().putExtra("SUPER_ADMIN_EMAIL", SUPER)
                        .putExtra("TARGET_ADMIN_EMAIL", TEACHER)).create().get();

        activity.findViewById(R.id.buttonEdit).performClick();

        EditText email = activity.findViewById(R.id.editTextEmail);
        assertFalse(email.isEnabled());
        assertFalse(email.isFocusable());
        assertEquals(TEACHER, email.getText().toString());
        assertTrue(activity.findViewById(R.id.editTextFullName).isEnabled());
        assertTrue(activity.findViewById(R.id.editTextPhone).isEnabled());
    }

    private static void collect(View view, List<TextView> found) {
        if (view instanceof TextView && !(view instanceof EditText)) found.add((TextView) view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), found);
        }
    }

    @Test public void addStudentDialogMarksRequiredLabelsWithRedStar() throws Exception {
        StudentManagementActivity activity =
                Robolectric.buildActivity(StudentManagementActivity.class, new Intent()).get();
        set(activity, "dbHelper", db());
        Method show = StudentManagementActivity.class.getDeclaredMethod(
                "showAddEditDialog", StudentManagementActivity.StudentItem.class);
        show.setAccessible(true); show.invoke(activity, new Object[]{null});
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();

        List<TextView> labels = new ArrayList<>();
        collect(dialog.getWindow().getDecorView(), labels);
        int red = ContextCompat.getColor(activity, R.color.student_required);
        List<String> redStarred = new ArrayList<>();
        for (TextView label : labels) {
            if (!(label.getText() instanceof Spanned)) continue;
            Spanned text = (Spanned) label.getText();
            for (ForegroundColorSpan span : text.getSpans(0, text.length(), ForegroundColorSpan.class)) {
                if (span.getForegroundColor() == red
                        && "*".contentEquals(text.subSequence(text.getSpanStart(span), text.getSpanEnd(span)))) {
                    redStarred.add(text.toString());
                }
            }
        }
        assertEquals(java.util.Arrays.asList("Mã sinh viên *", "Họ và tên *", "Mật khẩu điểm danh *"),
                redStarred);
        dialog.dismiss();
    }

    private static String stored(String id) {
        try (Cursor c = db().getReadableDatabase().rawQuery(
                "SELECT checkin_password FROM students WHERE student_id=?", new String[]{id})) {
            assertTrue(c.moveToFirst());
            return c.getString(0);
        }
    }

    @Test public void oldPlaintextCheckinPasswordsAreHashedOnce() throws Exception {
        String hashed = CheckinCredential.hash("kept123");
        db().getWritableDatabase().execSQL(
                "INSERT INTO students(student_id,full_name,checkin_password) VALUES('OLD','A','matkhau123')");
        db().getWritableDatabase().execSQL(
                "INSERT INTO students(student_id,full_name,checkin_password) VALUES('NEW','B',?)",
                new Object[]{hashed});
        db().getWritableDatabase().execSQL(
                "INSERT INTO students(student_id,full_name,checkin_password) VALUES('NONE','C','')");

        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            assertEquals(1, (int) worker.submit(() -> db().hashPlaintextCheckinPasswords())
                    .get(60, TimeUnit.SECONDS));
            assertEquals(0, (int) worker.submit(() -> db().hashPlaintextCheckinPasswords())
                    .get(60, TimeUnit.SECONDS));
        } finally { worker.shutdownNow(); }

        assertTrue(CheckinCredential.encoded(stored("OLD")));
        assertTrue(CheckinCredential.verify("matkhau123", stored("OLD")));
        assertEquals(hashed, stored("NEW"));
        assertEquals("", stored("NONE"));
    }
}
