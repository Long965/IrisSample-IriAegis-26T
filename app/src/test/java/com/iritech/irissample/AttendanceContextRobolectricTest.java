package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=23)
public class AttendanceContextRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        AccessPolicy.signOut(); AuthorizedTestSession.start(context); db = DatabaseHelper.getInstance(context);
        db.createSubject("CTX", "Test Course", null, db.getAdminIdByEmail(AccessPolicy.email()), null);
        AttendanceContextGuard.preferences(context, "CTX").edit().clear().commit();
    }
    @After public void cleanup() {
        AttendanceContextGuard.preferences(context, "CTX").edit().clear().commit();
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    @Test public void offAllowsExistingFlowButWifiWithoutPermissionFailsClosed() {
        assertEquals(AttendanceContextPolicy.Verdict.PASS, AttendanceContextGuard.check(context, "CTX"));
        AttendanceContextGuard.preferences(context, "CTX").edit().putString("mode", "WIFI")
                .putString("bssid", "12:34:56:78:9a:bc").commit();
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, AttendanceContextGuard.check(context, "CTX"));
    }
    @Test public void configurationDoesNotCrossAccountsAndUnknownPolicyFailsClosed() {
        AttendanceContextGuard.preferences(context, "CTX").edit().putString("mode", "CORRUPT").commit();
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, AttendanceContextGuard.check(context, "CTX"));
        AccessPolicy.signIn("other@example.invalid");
        assertEquals(AttendanceContextPolicy.Verdict.PASS, AttendanceContextGuard.check(context, "CTX"));
    }
    @Test public void settingsRequireCapturedIdentityAndCloseAfterLogout() {
        try (var controller = Robolectric.buildActivity(AttendanceContextActivity.class,
                AttendanceContextActivity.intent(context, "CTX")).setup()) {
            assertFalse(controller.get().isFinishing());
            AccessPolicy.signOut(); controller.pause().resume(); assertTrue(controller.get().isFinishing());
        }
        try (var missing = Robolectric.buildActivity(AttendanceContextActivity.class,
                new Intent(context, AttendanceContextActivity.class)).create()) { assertTrue(missing.get().isFinishing()); }
    }
    @Test public void localWriterDoesNotRecordWhenConfiguredContextCannotBeVerified() {
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('SCTX','Fixture')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('SCTX','CTX')");
        AttendanceContextGuard.preferences(context, "CTX").edit().putString("mode", "GPS")
                .putString("lat", "10").putString("lon", "106").putString("radius", "100").commit();
        assertFalse(AttendanceRecorder.record(context, "SCTX", "CTX"));
        try (var rows = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM checkin_history WHERE student_id='SCTX'", null)) {
            assertTrue(rows.moveToFirst()); assertEquals(0, rows.getInt(0));
        }
    }
}
