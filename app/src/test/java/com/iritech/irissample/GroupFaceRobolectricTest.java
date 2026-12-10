package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic local records and rejected results; no camera, model or real liveness. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=23, application=android.app.Application.class)
public class GroupFaceRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private GroupFaceRepository repository;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();
        AccessPolicy.signOut(); AuthorizedTestSession.start(context); db = DatabaseHelper.getInstance(context);
        db.createSubject("GROUP", "Synthetic", null, db.getAdminIdByEmail(AccessPolicy.email()), null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Fixture'),('S2','Other')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','GROUP')");
        AttendanceContextGuard.preferences(context,"GROUP").edit().clear().commit();
        repository = new GroupFaceRepository(context,"GROUP",ExistingStudentEnrollmentRepository.identity(context));
    }
    @Test public void membershipAndIdentityAreRecheckedBeforeWriter() {
        assertTrue(repository.authorized()); assertTrue(repository.enrolled("S1")); assertFalse(repository.enrolled("S2"));
        assertFalse(repository.recordVerified("S2"));
        AccessPolicy.signOut(); assertFalse(repository.authorized()); assertFalse(repository.recordVerified("S1"));
    }
    @Test public void supervisedWriterRetainsDuplicateAndContextGuards() {
        assertTrue(repository.recordVerified("S1")); assertFalse(repository.recordVerified("S1"));
        db.getWritableDatabase().execSQL("DELETE FROM checkin_history WHERE student_id='S1'");
        AttendanceContextGuard.preferences(context,"GROUP").edit().putString("mode","WIFI")
                .putString("bssid","12:34:56:78:9a:bc").commit();
        assertFalse(repository.recordVerified("S1"));
    }
    @Test public void serverModeAndMissingIdentityCannotOpenGroupCamera() {
        new AndroidSyncPrefs(context).setServerMode(true); assertFalse(repository.authorized());
        try (var missing = Robolectric.buildActivity(GroupFaceActivity.class,
                new Intent(context,GroupFaceActivity.class)).create()) { assertTrue(missing.get().isFinishing()); }
        try (var server = Robolectric.buildActivity(GroupFaceActivity.class,
                GroupFaceActivity.intent(context,"GROUP")).create()) { assertTrue(server.get().isFinishing()); }
    }
    @Test public void savingTheTickedListSkipsRecordedStudentsAndClaimsNoFaceVerification() throws Exception {
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S2','GROUP')");
        assertTrue(repository.recordConfirmed("S2"));
        try (var activity = Robolectric.buildActivity(GroupFaceActivity.class, GroupFaceActivity.intent(context,"GROUP")).setup()) {
            activity.get().saveChecked(java.util.Arrays.asList("S1","S2"));
            var field = GroupFaceActivity.class.getDeclaredField("worker"); field.setAccessible(true);
            ((java.util.concurrent.ExecutorService) field.get(activity.get())).submit(() -> {}).get();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        }
        try (var rows=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM checkin_history",null)) { assertTrue(rows.moveToFirst()); assertEquals(2,rows.getInt(0)); }
        try (var rows=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM local_face_sources",null)) { assertTrue(rows.moveToFirst()); assertEquals(0,rows.getInt(0)); }
    }
    @Test public void foregroundReturnRestoresCaptureControlWithoutRunningRecognition() {
        try (var activity = Robolectric.buildActivity(GroupFaceActivity.class, GroupFaceActivity.intent(context,"GROUP")).setup()) {
            android.widget.TextView button = findText(activity.get().getWindow().getDecorView(),context.getString(R.string.group_face_capture));
            assertNotNull(button); button.setEnabled(false);
            activity.pause().resume(); assertTrue(button.isEnabled());
        }
    }
    @Test public void mismatchedVerificationResultNeverWritesAttendance() throws Exception {
        try (var activity = Robolectric.buildActivity(GroupFaceActivity.class, GroupFaceActivity.intent(context,"GROUP")).setup()) {
            java.lang.reflect.Field verifying = GroupFaceActivity.class.getDeclaredField("verifying"); verifying.setAccessible(true); verifying.set(activity.get(),"S1");
            activity.get().onActivityResult(64,android.app.Activity.RESULT_OK,new Intent()
                    .putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED,true).putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,"S2"));
            try(var rows=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM checkin_history",null)) { assertTrue(rows.moveToFirst());assertEquals(0,rows.getInt(0)); }
        }
    }
    private android.widget.TextView findText(android.view.View view,String text) {
        if(view instanceof android.widget.TextView && text.contentEquals(((android.widget.TextView)view).getText()))return (android.widget.TextView)view;
        if(view instanceof android.view.ViewGroup)for(int i=0;i<((android.view.ViewGroup)view).getChildCount();i++){
            android.widget.TextView found=findText(((android.view.ViewGroup)view).getChildAt(i),text);if(found!=null)return found;
        }
        return null;
    }
    @After public void cleanup() {
        AttendanceContextGuard.preferences(context,"GROUP").edit().clear().commit();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
}
