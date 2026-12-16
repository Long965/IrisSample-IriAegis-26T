package com.iritech.irissample;

import android.content.Context;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=23,application=android.app.Application.class)
public class AttendancePdfRobolectricTest {
    private Context context;private DatabaseHelper db;private AttendancePdfRepository repository;
    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");
        new File(context.getNoBackupFilesDir(),"local-operation-audit.db").delete();
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();AccessPolicy.signOut();AuthorizedTestSession.start(context);
        db=DatabaseHelper.getInstance(context);db.createSubject("PDF","Synthetic",null,db.getAdminIdByEmail(AccessPolicy.email()),null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('A','Synthetic Alpha'),('B','Synthetic Beta'),('OTHER','Out of course')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('A','PDF'),('B','PDF')");
        db.getWritableDatabase().execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES"
                +"('A','PDF','2026-12-01','07:00:00'),('A','PDF','01/12/2026','07:01:00'),('B','PDF','2026-12-02','07:00:00'),('A','PDF','2026-02-31','07:00:00')");
        repository=new AttendancePdfRepository(context,"PDF",ExistingStudentEnrollmentRepository.identity(context));
    }
    @Test public void localReportDeduplicatesMixedDateFormatsAndSeparatesMissingFromAbsence()throws Exception{
        var data=repository.load("","","2026-12-01","2026-12-02",20);assertEquals(2,data.rows.size());
        for(var row:data.rows){assertEquals(2,row.eligible);assertEquals(1,row.present);assertEquals(0,row.absent);assertEquals(1,row.unrecorded);assertTrue(data.warning(row));}
        assertEquals(0,repository.load("","","2026-12-03","2026-12-03",20).rows.get(0).eligible);
    }
    @Test @Config(sdk=29) public void gradeCsvIsAuditedAndFailsWhenProviderCloseFails()throws Exception{
        var data=repository.load("","",null,null,20);
        byte[] csv=AttendanceGradeCsv.render(data);
        assertThrows(IOException.class,()->CsvDocumentTransfer.write(context,()->new ByteArrayOutputStream(){
            @Override public void close()throws IOException{throw new IOException("synthetic provider failure");}
        },()->true,audit->audit.beginGradeCsvExport(repository,data.id),out->out.write(csv)));
        try(LocalOperationAudit audit=new LocalOperationAudit(context)){
            assertTrue(audit.read(0,100).stream().anyMatch(row->"ATTENDANCE_GRADE_CSV_EXPORT".equals(row.action)&&"FAILURE".equals(row.result)));
        }
    }
    @Test public void filteredStudentCannotBeExportedAfterEnrollmentRevocation()throws Exception{
        repository.restrictStudent("A");
        var data=repository.load("","",null,null,20,AttendanceGradePolicy.defaults(),"A");assertEquals(1,data.rows.size());assertEquals("A",data.rows.get(0).id);
        db.getWritableDatabase().execSQL("DELETE FROM enrollments WHERE student_id='A' AND subject_id='PDF'");
        assertFalse(repository.authorized());
        assertThrows(SecurityException.class,()->repository.load("","",null,null,20));
    }
    @Test public void fileHashDetectsChangedBytesAndIsScopedToOriginalCourseIdentity()throws Exception{
        var data=repository.load("","",null,null,20);byte[] original="%PDF synthetic bytes".getBytes(StandardCharsets.UTF_8);
        var registry=new AttendancePdfRegistry(context,repository);registry.register(data,AttendancePdfSnapshot.sha256(original));
        assertEquals(AttendancePdfRegistry.Verdict.MATCH,registry.verify(data.id,new ByteArrayInputStream(original),()->true));
        assertEquals(AttendancePdfRegistry.Verdict.DIFFERENT,registry.verify(data.id,new ByteArrayInputStream("edited".getBytes(StandardCharsets.UTF_8)),()->true));
        assertThrows(IOException.class,()->registry.register(data,AttendancePdfSnapshot.sha256(original)));
        AccessPolicy.signOut();assertThrows(SecurityException.class,()->registry.verify(data.id,new ByteArrayInputStream(original),()->true));
    }
    @Test @Config(sdk=29) public void providerCloseFailureIsNotSuccessAndDoesNotRegisterOriginal()throws Exception{
        var data=repository.load("","",null,null,20);byte[] bytes="%PDF synthetic bytes".getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class,()->AttendancePdfTransfer.write(context,repository,data,bytes,()->new ByteArrayOutputStream(){
            @Override public void close()throws IOException{throw new IOException("synthetic provider close failure");}},()->true));
        assertEquals(AttendancePdfRegistry.Verdict.UNKNOWN,new AttendancePdfRegistry(context,repository).verify(data.id,new ByteArrayInputStream(bytes),()->true));
        try(LocalOperationAudit audit=new LocalOperationAudit(context)){var events=audit.read(0,20);assertEquals("FAILURE",events.get(0).result);}
    }
    @Test @Config(sdk=29) public void successfulWriteRegistersExactBytesAndAudit()throws Exception{
        var data=repository.load("","",null,null,20);byte[] bytes="%PDF synthetic bytes".getBytes(StandardCharsets.UTF_8);ByteArrayOutputStream out=new ByteArrayOutputStream();
        AttendancePdfTransfer.write(context,repository,data,bytes,()->out,()->true);assertArrayEquals(bytes,out.toByteArray());
        assertEquals(AttendancePdfRegistry.Verdict.MATCH,new AttendancePdfRegistry(context,repository).verify(data.id,new ByteArrayInputStream(bytes),()->true));
        try(LocalOperationAudit audit=new LocalOperationAudit(context)){var events=audit.read(0,20);assertEquals("SUCCESS",events.get(0).result);assertEquals("ATTENDANCE_PDF_EXPORT",events.get(0).action);}
    }
    @Test public void staleSessionCannotReadExportOrOpenActivity()throws Exception{
        AccessPolicy.signOut();assertThrows(SecurityException.class,()->repository.load("","",null,null,20));
        try(var activity=Robolectric.buildActivity(AttendancePdfActivity.class,AttendancePdfActivity.intent(context,"PDF")).create()){assertTrue(activity.get().isFinishing());}
    }
    @After public void cleanup(){AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");}
}
