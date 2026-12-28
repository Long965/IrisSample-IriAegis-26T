package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic evidence/SQLite only. No device, biometric enrollment or production data. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=23, application=android.app.Application.class)
public class AttendanceExceptionRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private AttendanceExceptionRepository repository;
    private byte[] evidence;
    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();
        AccessPolicy.signOut();AuthorizedTestSession.start(context);db=DatabaseHelper.getInstance(context);
        db.createSubject("EXC","Synthetic",null,db.getAdminIdByEmail(AccessPolicy.email()),null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Fixture')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S1','EXC','Enrolled')");
        repository=new AttendanceExceptionRepository(context,"EXC",ExistingStudentEnrollmentRepository.identity(context));
        Bitmap bitmap=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.BLUE);
        java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,80,bytes);bitmap.recycle();evidence=bytes.toByteArray();
    }
    private String submit(String kind){return repository.submit("S1",kind,"Synthetic reason for exception",evidence);}
    private int count(String table){try(var rows=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM "+table,null)){assertTrue(rows.moveToFirst());return rows.getInt(0);}}
    @Test public void creationNeedsEvidenceReasonAndMembershipWithoutAttendanceWrite(){
        assertThrows(IllegalArgumentException.class,()->repository.submit("S1","ATTENDANCE","short",evidence));
        assertThrows(IllegalArgumentException.class,()->repository.submit("S1","ATTENDANCE","Valid synthetic reason",new byte[0]));
        assertThrows(SecurityException.class,()->repository.submit("OTHER","ATTENDANCE","Valid synthetic reason",evidence));
        String id=submit("ATTENDANCE");assertEquals(0,count("checkin_history"));assertEquals("PENDING",repository.list(0).get(0).status);
        assertArrayEquals(evidence,repository.evidence(id));
    }
    @Test public void approvalRecordsExactlyOnceAndIncludesDecisionAudit(){
        String id=submit("ATTENDANCE");repository.decide(id,true,"Identity and evidence checked");
        assertEquals(1,count("checkin_history"));assertEquals("APPROVED",repository.list(0).get(0).status);
        assertThrows(IllegalStateException.class,()->repository.decide(id,true,"Repeated approval attempt"));
        assertEquals(1,count("checkin_history"));
        try(var rows=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM local_mutation_events WHERE action='EXCEPTION_APPROVE' AND target_id=?",new String[]{id})){
            assertTrue(rows.moveToFirst());assertEquals(1,rows.getInt(0));
        }
    }
    @Test public void failedDecisionAuditRollsBackAttendanceAndDecision(){
        String id=submit("ATTENDANCE");
        db.getWritableDatabase().execSQL("CREATE TRIGGER exception_test_fail BEFORE INSERT ON local_mutation_events WHEN NEW.action='EXCEPTION_APPROVE' BEGIN SELECT RAISE(ABORT,'Synthetic audit failure'); END");
        assertThrows(RuntimeException.class,()->repository.decide(id,true,"Synthetic checked evidence"));
        assertEquals(0,count("checkin_history"));assertEquals(0,count("local_attendance_exception_decisions"));
        assertEquals("PENDING",repository.list(0).get(0).status);
    }
    @Test public void duplicateDoesNotApprovePendingRequest(){
        String id=submit("ATTENDANCE");
        assertTrue(AttendanceRecorder.record(context,"S1","EXC"));
        assertThrows(IllegalStateException.class,()->repository.decide(id,true,"Synthetic checked evidence"));assertEquals("PENDING",repository.list(0).get(0).status);
    }
    @Test public void rejectionAndFaceApprovalNeverRecordAttendanceOrOverwriteTemplate(){
        repository.decide(submit("ATTENDANCE"),false,"Evidence not sufficient today");
        repository.decide(submit("FACE_UPDATE"),true,"Proceed to protected reenrollment");
        assertEquals(0,count("checkin_history"));assertEquals(2,count("local_attendance_exception_decisions"));
        try(var rows=db.getReadableDatabase().rawQuery("SELECT embedding_512 FROM students WHERE student_id='S1'",null)){assertTrue(rows.moveToFirst());assertTrue(rows.isNull(0));}
    }
    @Test public void immutableEvidenceAndSessionBoundaryAreEnforced(){
        String id=submit("ATTENDANCE");
        assertThrows(RuntimeException.class,()->db.getWritableDatabase().execSQL("UPDATE local_attendance_exceptions SET reason='changed' WHERE request_id=?",new Object[]{id}));
        assertThrows(RuntimeException.class,()->db.getWritableDatabase().execSQL("DELETE FROM local_attendance_exceptions WHERE request_id=?",new Object[]{id}));
        AccessPolicy.signOut();assertThrows(SecurityException.class,()->repository.list(0));
        assertThrows(SecurityException.class,()->repository.decide(id,true,"Must reject stale identity"));
    }
    @Test public void serverModeCannotUseLocalExceptionActivity(){
        new AndroidSyncPrefs(context).setServerMode(true);assertFalse(repository.authorized());
        try(var activity=Robolectric.buildActivity(AttendanceExceptionActivity.class,AttendanceExceptionActivity.intent(context,"EXC")).create()){
            assertTrue(activity.get().isFinishing());
        }
    }
    @Test public void reusedSubjectCodeCannotExposeOrApproveOldEvidence() {
        String id = submit("ATTENDANCE");
        db.getWritableDatabase().execSQL("DELETE FROM enrollments WHERE subject_id='EXC'");
        db.getWritableDatabase().execSQL("DELETE FROM subjects WHERE subject_id='EXC'");
        db.createSubject("EXC","New class",null,db.getAdminIdByEmail(AccessPolicy.email()),null);
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S1','EXC','Enrolled')");
        assertTrue(repository.list(0).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> repository.evidence(id));
        assertThrows(IllegalStateException.class, () -> repository.decide(id,true,"Stale request must fail"));
        assertEquals(1,count("local_attendance_exceptions"));
        assertEquals(0,count("checkin_history"));
        assertEquals(submit("ATTENDANCE"), repository.list(0).get(0).id);
    }
    @After public void cleanup(){
        java.util.Arrays.fill(evidence,(byte)0);AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");
    }
}
