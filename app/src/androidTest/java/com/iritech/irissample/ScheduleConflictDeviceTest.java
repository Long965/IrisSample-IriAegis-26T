package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.iritech.irissample.database.StudentRepository;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Private QA database; intended to run against the existing qa application variant. */
@RunWith(AndroidJUnit4.class)
public class ScheduleConflictDeviceTest {
    private Context context;
    private DatabaseHelper helper;
    private String teacher;
    @Before public void setup() {
        Context target=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Assume.assumeTrue("Use the isolated qa variant", target.getPackageName().endsWith(".qa"));
        context=new Cv1TestContext(target);
        assertTrue(context.getDatabasePath("attendance.db").getPath().contains("cv1-instrumentation"));
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        new com.iritech.irissample.sync.data.AndroidSyncPrefs(context).setServerMode(false);
        helper=DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin("schedule-qa@example.invalid","test-only-password","QA","","","",null,""));
        AccessPolicy.signIn("schedule-qa@example.invalid");
        teacher=helper.getAdminIdByEmail("schedule-qa@example.invalid");
    }
    @After public void cleanup() {
        if (context == null) return;
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        if(context!=null) context.deleteDatabase("attendance.db");
    }
    private void course(String id,String slot,String owner) {
        assertTrue(helper.createSubject(id,id,slot,teacher,owner)!=-1);
    }
    @Test public void instructorOverlapRejectedAndAdjacentAllowed() {
        course("A","Thứ 2 - 7:00 đến 9:00",teacher);
        assertThrows(ScheduleConflictGuard.Conflict.class,()->course("B","Thứ 2 - 8:00 đến 10:00",teacher));
        course("C","Thứ 2 - 9:00 đến 11:00",teacher);
        course("D","Thứ 2 - 8:00 đến 10:00",null);
        assertThrows(ScheduleConflictGuard.Conflict.class,()->helper.assignInstructor("D",teacher));
        assertTrue(helper.assignInstructor("A",null));
    }
    @Test public void roomEnrollmentAndReverseScheduleCheckUseRealSQLite() {
        course("A","Thứ 2 - 7:00 đến 9:00",null);
        course("B","Thứ 2 - 8:00 đến 10:00",null);
        course("C","Thứ 2 - 9:00 đến 11:00",null);
        helper.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S','QA'),('T','QA')");
        FaceDatabase room=FaceDatabase.getInstance(context);
        StudentRepository students=new StudentRepository(room);
        assertTrue(students.enrollExisting("S","A"));
        assertFalse(students.enrollExisting("S","A"));
        assertThrows(ScheduleConflictGuard.Conflict.class,()->room.runInTransaction(()->{
            students.enrollExisting("T","B"); students.enrollExisting("S","B");
        }));
        try(Cursor c=helper.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM enrollments WHERE subject_id='B'",null)) {
            assertTrue(c.moveToFirst()); assertEquals(0,c.getInt(0));
        }
        assertTrue(students.enrollExisting("S","C"));
        assertThrows(ScheduleConflictGuard.Conflict.class,()->helper.updateSubjectBySuperAdmin("C","C","Thứ 2 - 8:00 đến 10:00",null));
        try(Cursor c=helper.getSubjectById("C")) {
            assertTrue(c.moveToFirst()); assertEquals("Thứ 2 - 9:00 đến 11:00",c.getString(c.getColumnIndexOrThrow("time_slot")));
        }
    }
    @Test public void lastSemesterSundayTailOverlapsMonday() {
        assertTrue(ScheduleOverlap.overlaps("Chủ nhật - 23:00 đến 01:00","06/12/2026","06/12/2026",
                "Thứ 2 - 00:30 đến 02:00","2026-12-07","2026-12-07"));
    }
    @Test public void pickerHasExactlyEightDpGapOnDevice() throws Exception {
        android.app.Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
        Context target=instrumentation.getTargetContext();
        DatabaseHelper uiDatabase=DatabaseHelper.getInstance(target);
        if(uiDatabase.getAdminRole("schedule-qa@example.invalid")==null)
            assertTrue(uiDatabase.insertSuperAdmin("schedule-qa@example.invalid","test-only-password","QA","","","",null,""));
        String fixture="PAGE_"+java.util.UUID.randomUUID().toString().replace("-","");
        assertTrue(uiDatabase.createSubject(fixture,"Pager QA","Thứ 3 - 7:00 đến 9:00",
                uiDatabase.getAdminIdByEmail("schedule-qa@example.invalid"),null)!=-1);
        for(int i=0;i<21;i++) uiDatabase.getWritableDatabase().execSQL(
                "INSERT INTO students(student_id,full_name) VALUES(?,?)",new Object[]{fixture+"_"+i,"QA "+i});
        android.content.Intent intent=new android.content.Intent(target,StudentListActivity.class)
                .putExtra("USER_EMAIL","schedule-qa@example.invalid").putExtra("subject_id",fixture)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        StudentListActivity activity=(StudentListActivity) instrumentation.startActivitySync(intent);
        try {
            instrumentation.runOnMainSync(()->ExistingStudentEnrollmentDialog.show(activity,fixture));
            instrumentation.waitForIdleSync();
            java.util.concurrent.atomic.AtomicBoolean laidOut=new java.util.concurrent.atomic.AtomicBoolean();
            for(int attempt=0;attempt<150&&!laidOut.get();attempt++) {
                instrumentation.runOnMainSync(()->{
                    ExistingStudentEnrollmentDialog fragment=(ExistingStudentEnrollmentDialog)activity.getSupportFragmentManager()
                            .findFragmentByTag(ExistingStudentEnrollmentDialog.TAG);
                    laidOut.set(fragment!=null&&fragment.requireDialog().findViewById(R.id.enrollmentPrevious).getWidth()>0);
                });
                if(!laidOut.get()) Thread.sleep(20);
            }
            assertTrue("Pager must finish layout",laidOut.get());
            instrumentation.runOnMainSync(()->{
                ExistingStudentEnrollmentDialog fragment=(ExistingStudentEnrollmentDialog)activity.getSupportFragmentManager()
                        .findFragmentByTag(ExistingStudentEnrollmentDialog.TAG);
                assertNotNull(fragment);
                android.view.View previous=fragment.requireDialog().findViewById(R.id.enrollmentPrevious);
                android.view.View next=fragment.requireDialog().findViewById(R.id.enrollmentNext);
                int gap=previous.getLayoutDirection()==android.view.View.LAYOUT_DIRECTION_RTL
                        ? previous.getLeft()-next.getRight() : next.getLeft()-previous.getRight();
                assertEquals(activity.getResources().getDimensionPixelSize(R.dimen.ui_spacing_sm),gap);
                assertEquals(previous.getHeight(),next.getHeight());
                assertTrue(Math.abs(previous.getWidth()-next.getWidth())<=1);
                fragment.dismissNow();
            });
        } finally {
            instrumentation.runOnMainSync(activity::finish);
            instrumentation.waitForIdleSync();
            uiDatabase.getWritableDatabase().delete("subjects","subject_id=?",new String[]{fixture});
            for(int i=0;i<21;i++) uiDatabase.getWritableDatabase().delete("students","student_id=?",new String[]{fixture+"_"+i});
        }
    }
    @Test public void concurrentEnrollmentsCannotBothCommit() throws Exception {
        course("A","Thứ 2 - 7:00 đến 9:00",null);
        course("B","Thứ 2 - 8:00 đến 10:00",null);
        helper.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S','QA')");
        StudentRepository students=new StudentRepository(FaceDatabase.getInstance(context));
        runRace(()->students.enrollExisting("S","A"),()->students.enrollExisting("S","B"));
        try(Cursor c=helper.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM enrollments WHERE student_id='S'",null)) {
            assertTrue(c.moveToFirst()); assertEquals(1,c.getInt(0));
        }
    }
    @Test public void scheduleEditAndEnrollmentCannotCreateConflictConcurrently() throws Exception {
        course("A","Thứ 2 - 7:00 đến 9:00",null);
        course("B","Thứ 2 - 9:00 đến 11:00",null);
        helper.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S','QA')");
        StudentRepository students=new StudentRepository(FaceDatabase.getInstance(context));
        assertTrue(students.enrollExisting("S","A"));
        runRace(()->students.enrollExisting("S","B"),
                ()->helper.updateSubjectBySuperAdmin("B","B","Thứ 2 - 8:00 đến 10:00",null));
        try(Cursor membership=helper.getReadableDatabase().rawQuery("SELECT 1 FROM enrollments WHERE student_id='S' AND subject_id='B'",null);
            Cursor subject=helper.getSubjectById("B")) {
            assertTrue(subject.moveToFirst());
            if(membership.moveToFirst()) assertEquals("Thứ 2 - 9:00 đến 11:00",subject.getString(subject.getColumnIndexOrThrow("time_slot")));
            else assertEquals("Thứ 2 - 8:00 đến 10:00",subject.getString(subject.getColumnIndexOrThrow("time_slot")));
        }
    }
    private void runRace(java.util.concurrent.Callable<Boolean> first,java.util.concurrent.Callable<Boolean> second) throws Exception {
        java.util.concurrent.ExecutorService workers=java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start=new java.util.concurrent.CountDownLatch(1);
        java.util.List<java.util.concurrent.Future<Boolean>> results=new java.util.ArrayList<>();
        try {
            for(java.util.concurrent.Callable<Boolean> action:java.util.Arrays.asList(first,second))
                results.add(workers.submit(()->{
                    start.await();
                    try { return action.call(); }
                    catch(ScheduleConflictGuard.Conflict conflict) { return false; }
                }));
            start.countDown(); int successes=0;
            for(java.util.concurrent.Future<Boolean> result:results)
                if(result.get(30,java.util.concurrent.TimeUnit.SECONDS)) successes++;
            assertEquals("Exactly one competing mutation may commit",1,successes);
        } finally { start.countDown(); workers.shutdownNow(); }
    }}
