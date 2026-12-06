package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.*;
import java.util.List;
import okhttp3.*;
import okio.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic streams and private fixture databases only; no network or device. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class SessionReportDocumentTransferRobolectricTest {
    private Context context;
    private AndroidSyncPrefs prefs;
    private File auditFile;
    private static final String EMAIL = "report-transfer@example.invalid";
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();
        auditFile = new File(context.getNoBackupFilesDir(),"local-operation-audit.db"); auditFile.delete();
        AccessPolicy.signOut();
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(EMAIL,"fixture-password","QA","","","",null,""));
        AccessPolicy.signIn(EMAIL);
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
        prefs = new AndroidSyncPrefs(context); prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:5000/"); prefs.setServerAccountId("fixture-actor");
        prefs.setScopeSignature("fixture-scope"); prefs.setAuthToken("synthetic-access");
    }
    @After public void cleanup() {
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db"); auditFile.delete();
    }
    private AttendanceSessionRepository repository(boolean teacher) {
        return new AttendanceSessionRepository(context, teacher
                ? DatabaseHelper.getInstance(context).getAdminIdByEmail(EMAIL) : "QA",
                AttendanceSessionRepository.identity(context), null, teacher);
    }
    private List<LocalOperationAudit.Row> rows() {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) { return audit.read(0,100); }
    }
    private ResponseBody csv() { return ResponseBody.create(MediaType.parse("text/csv"),"student_id\nSYNTHETIC\n"); }
    private void outcome(String result, boolean teacher) {
        List<LocalOperationAudit.Row> events = rows(); assertEquals(2,events.size());
        LocalOperationAudit.Row terminal = events.get(0), started = events.get(1);
        assertEquals(result,terminal.result); assertEquals("STARTED",started.result);
        assertEquals(started.operationId,terminal.operationId);
        assertEquals("fixture-actor",terminal.actorId);
        assertEquals(teacher ? "TEACHER_REPORT_EXPORT" : "SESSION_REPORT_EXPORT",terminal.action);
        assertEquals(teacher ? "ADMIN" : "SUBJECT",terminal.targetType);
        assertEquals(teacher ? DatabaseHelper.getInstance(context).getAdminIdByEmail(EMAIL) : "QA",terminal.targetId);
        assertTrue(terminal.timestamp >= started.timestamp);
    }
    @Test public void courseExportRecordsSuccessOnlyAfterOutputClose() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override public void close() throws IOException {
                assertEquals(1,rows().size()); assertEquals("STARTED",rows().get(0).result); super.close();
            }
        };
        new SessionReportDocumentTransfer(context,repository(false)).copy(csv(),()->out,()->true);
        assertEquals("student_id\nSYNTHETIC\n",out.toString("UTF-8")); outcome("SUCCESS",false);
    }
    @Test public void teacherExportCapturesTeacherTarget() throws Exception {
        new SessionReportDocumentTransfer(context,repository(true)).copy(csv(),ByteArrayOutputStream::new,()->true);
        outcome("SUCCESS",true);
    }
    @Test public void outputCloseFailureRecordsFailure() throws Exception {
        try {
            new SessionReportDocumentTransfer(context,repository(false)).copy(csv(),()->new ByteArrayOutputStream() {
                @Override public void close() throws IOException { throw new IOException("synthetic close failure"); }
            },()->true); fail();
        } catch (IOException expected) { }
        outcome("FAILURE",false);
    }
    @Test public void nullProviderRecordsFailure() throws Exception {
        try { new SessionReportDocumentTransfer(context,repository(false)).copy(csv(),()->null,()->true); fail(); }
        catch (IOException expected) { }
        outcome("FAILURE",false);
    }
    @Test public void staleGenerationDoesNotOpenProviderOrCreateEvent() throws Exception {
        AttendanceSessionRepository repo = repository(false);
        context.getSharedPreferences("attendance_sync_preferences",0).edit()
                .putLong("session_generation",prefs.getSessionGeneration()+1).commit();
        try { new SessionReportDocumentTransfer(context,repo).copy(csv(),()->{fail("provider opened");return null;},()->true); fail(); }
        catch (SecurityException expected) { }
        assertTrue(rows().isEmpty());
    }
    @Test public void destroyedActivityDoesNotOpenProviderOrCreateEvent() throws Exception {
        try { new SessionReportDocumentTransfer(context,repository(false)).copy(csv(),()->{fail("provider opened");return null;},()->false); fail(); }
        catch (SecurityException expected) { }
        assertTrue(rows().isEmpty());
    }
    @Test public void sessionChangeDuringReadRejectsChunk() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BufferedSource source = Okio.buffer(new ForwardingSource(new Buffer().writeUtf8("SYNTHETIC")) {
            @Override public long read(Buffer sink,long count) throws IOException {
                long result = super.read(sink,count); AccessPolicy.signOut(); return result;
            }
        });
        ResponseBody response = new ResponseBody() {
            public MediaType contentType() { return MediaType.parse("text/csv"); }
            public long contentLength() { return -1; }
            public BufferedSource source() { return source; }
        };
        try { new SessionReportDocumentTransfer(context,repository(false)).copy(response,()->out,()->true); fail(); }
        catch (SecurityException expected) { }
        assertEquals(0,out.size()); AccessPolicy.signIn(EMAIL); outcome("FAILURE",false);
    }
    @Test public void sessionChangeDuringCloseCannotClaimSuccess() throws Exception {
        try {
            new SessionReportDocumentTransfer(context,repository(false)).copy(csv(),()->new ByteArrayOutputStream() {
                @Override public void close() { AccessPolicy.signOut(); }
            },()->true); fail();
        } catch (SecurityException expected) { }
        AccessPolicy.signIn(EMAIL); outcome("FAILURE",false);
    }
    @Test public void reportCannotBypassRepositoryAuthorizationThroughBackupEntry() {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            try { audit.begin(LocalOperationAudit.Action.SESSION_REPORT_EXPORT); fail(); }
            catch (IllegalArgumentException expected) { }
            assertTrue(audit.read(0,100).isEmpty());
        }
    }
    @Test public void versionOneMigrationPreservesEventsAndAppendOnlyProtection() {
        prefs.setServerMode(false);
        try (SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(auditFile,null)) {
            old.execSQL("CREATE TABLE events (sequence INTEGER PRIMARY KEY AUTOINCREMENT,event_id TEXT NOT NULL UNIQUE,"
                    + "operation_id TEXT NOT NULL,scope TEXT NOT NULL,actor_id TEXT NOT NULL,action TEXT NOT NULL,"
                    + "result TEXT NOT NULL CHECK(result IN ('STARTED','SUCCESS','FAILURE')),occurred_at INTEGER NOT NULL,UNIQUE(operation_id,result))");
            old.execSQL("CREATE INDEX events_scope_sequence ON events(scope,sequence)");
            old.execSQL("CREATE TRIGGER events_no_update BEFORE UPDATE ON events BEGIN SELECT RAISE(ABORT,'Audit is append only'); END");
            old.execSQL("CREATE TRIGGER events_no_delete BEFORE DELETE ON events BEGIN SELECT RAISE(ABORT,'Audit is append only'); END");
            old.execSQL("INSERT INTO events(event_id,operation_id,scope,actor_id,action,result,occurred_at) "
                    + "VALUES('old-event','old-operation','LOCAL_DEVICE','old-actor','DATABASE_BACKUP','SUCCESS',123)");
            old.setVersion(1);
        }
        List<LocalOperationAudit.Row> events = rows(); assertEquals(1,events.size());
        assertEquals("old-operation",events.get(0).operationId); assertEquals("old-actor",events.get(0).actorId);
        assertEquals("DATABASE",events.get(0).targetType); assertEquals("ATTENDANCE_DATABASE",events.get(0).targetId);
        try (SQLiteDatabase upgraded = SQLiteDatabase.openDatabase(auditFile.getPath(),null,SQLiteDatabase.OPEN_READWRITE)) {
            assertEquals(2,upgraded.getVersion());
            try (Cursor event = upgraded.rawQuery("SELECT event_id,occurred_at FROM events",null)) {
                assertTrue(event.moveToFirst()); assertEquals("old-event",event.getString(0)); assertEquals(123,event.getLong(1));
            }
            try { upgraded.delete("events",null,null); fail("deletion allowed"); }
            catch (android.database.sqlite.SQLiteException expected) { }
            try { upgraded.execSQL("UPDATE events SET target_id='changed'"); fail("update allowed"); }
            catch (android.database.sqlite.SQLiteException expected) { }
        }
    }
}
