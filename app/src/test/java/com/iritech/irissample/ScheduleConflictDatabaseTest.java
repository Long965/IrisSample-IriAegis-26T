package com.iritech.irissample;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=29)
public class ScheduleConflictDatabaseTest {
    private DatabaseHelper db;
    private String teacher;
    @Before public void setup() {
        com.iritech.irissample.database.face.FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db=DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin("schedule@example.invalid","test-only-password","QA","","","",null,""));
        AccessPolicy.signIn("schedule@example.invalid");
        teacher=db.getAdminIdByEmail("schedule@example.invalid");
    }
    @After public void cleanup() {
        AccessPolicy.signOut();
        com.iritech.irissample.database.face.FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }
    private void subject(String id,String slot,String instructor) {
        assertTrue(db.createSubject(id,id,slot,teacher,instructor)!=-1);
    }
    @Test public void creationRejectsOverlapAndAllowsAdjacent() {
        subject("A","Thứ 2 - 7:00 đến 9:00",teacher);
        assertThrows(ScheduleConflictGuard.Conflict.class,()->subject("B","Thứ 2 - 8:00 đến 10:00",teacher));
        try(android.database.Cursor c=db.getSubjectById("B")){assertFalse(c.moveToFirst());}
        subject("C","Thứ 2 - 9:00 đến 11:00",teacher);
        assertTrue(db.updateSubjectBySuperAdmin("A","Rename","Thứ 2 - 7:00 đến 9:00",teacher));
        assertThrows(ScheduleConflictGuard.Conflict.class,()->db.updateSubjectByAdmin("C",teacher,"C","Thứ 2 - 8:00 đến 10:00"));
    }
    @Test public void assignmentRejectsOverlapAndAllowsUnassignment() {
        subject("A","Thứ 2 - 7:00 đến 9:00",teacher);
        subject("B","Thứ 2 - 8:00 đến 10:00",null);
        assertThrows(ScheduleConflictGuard.Conflict.class,()->db.assignInstructor("B",teacher));
        assertTrue(db.assignInstructor("A",teacher));
        assertTrue(db.assignInstructor("A",null));
        assertTrue(db.assignInstructor("B",teacher));
    }
    @Test public void scheduleEditChecksStudentsAndRollsBack() {
        subject("A","Thứ 2 - 7:00 đến 9:00",null);
        subject("B","Thứ 2 - 9:00 đến 11:00",null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S','QA')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S','A','Enrolled'),('S','B','Enrolled')");
        assertThrows(ScheduleConflictGuard.Conflict.class,()->db.updateSubjectBySuperAdmin("B","B","Thứ 2 - 8:00 đến 10:00",null));
        try(android.database.Cursor c=db.getSubjectById("B")){assertTrue(c.moveToFirst());assertEquals("Thứ 2 - 9:00 đến 11:00",c.getString(c.getColumnIndexOrThrow("time_slot")));}
    }
    @Test public void enrollmentConflictRollsBackWholeBatch() throws Exception {
        subject("A","Thứ 2 - 7:00 đến 9:00",null);
        subject("B","Thứ 2 - 8:00 đến 10:00",null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S','QA'),('T','QA')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S','A','Enrolled')");
        int outboxBefore=count("sync_outbox"), auditBefore=count("local_mutation_events");
        java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            worker.submit(()->{
                com.iritech.irissample.database.face.FaceDatabase room=com.iritech.irissample.database.face.FaceDatabase.getInstance(RuntimeEnvironment.getApplication());
                com.iritech.irissample.database.StudentRepository students=new com.iritech.irissample.database.StudentRepository(room);
                assertThrows(ScheduleConflictGuard.Conflict.class,()->room.runInTransaction(()->{
                    students.enrollExisting("T","B");
                    students.enrollExisting("S","B");
                }));
                assertFalse(students.enrollExisting("S","A"));
            }).get();
        } finally { worker.shutdownNow(); }
        assertEquals(outboxBefore,count("sync_outbox"));
        assertEquals(auditBefore,count("local_mutation_events"));
        try(android.database.Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM enrollments WHERE subject_id='B'",null)){assertTrue(c.moveToFirst());assertEquals(0,c.getInt(0));}
    }    @Test public void concurrentCreationsCannotBothAssignTeacher() throws Exception {
        java.util.concurrent.ExecutorService workers=java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start=new java.util.concurrent.CountDownLatch(1);
        java.util.List<java.util.concurrent.Future<Boolean>> results=new java.util.ArrayList<>();
        try {
            for (String id : new String[]{"A","B"}) results.add(workers.submit(()->{
                start.await();
                try { return db.createSubject(id,id,"Thứ 2 - 7:00 đến 9:00",teacher,teacher)!=-1; }
                catch (ScheduleConflictGuard.Conflict conflict) { return false; }
            }));
            start.countDown(); int successes=0;
            for (java.util.concurrent.Future<Boolean> result : results) if(result.get(30,java.util.concurrent.TimeUnit.SECONDS)) successes++;
            assertEquals(1,successes);
        } finally { start.countDown(); workers.shutdownNow(); }
    }
    @Test public void cancelledEnrollmentDoesNotBlockNewSchedule() {
        subject("A","Thứ 2 - 7:00 đến 9:00",null);
        subject("B","Thứ 2 - 9:00 đến 11:00",null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S','QA')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S','A','Dropped'),('S','B','Enrolled')");
        assertTrue(db.updateSubjectBySuperAdmin("B","B","Thứ 2 - 8:00 đến 10:00",null));
    }    private int count(String table) {
        try(android.database.Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM "+table,null)) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }
    @Test public void legacyConflictsAllowMetadataEditsAndUnassignment() {
        subject("A","Thứ 2 - 7:00 đến 9:00",teacher);
        subject("B","Thứ 2 - 9:00 đến 11:00",teacher);
        db.getWritableDatabase().execSQL("UPDATE subjects SET time_slot='Thứ 2 - 8:00 đến 10:00' WHERE subject_id='B'");
        assertTrue(db.updateSubjectBySuperAdmin("B","Renamed","Thứ 2 - 8:00 đến 10:00",teacher));
        assertTrue(db.assignInstructor("B",teacher));
        assertTrue(db.assignInstructor("B",null));
    }}
