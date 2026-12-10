package com.iritech.irissample;
import android.content.Context;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.gson.*;
import com.iritech.irissample.sync.data.*;
import com.iritech.irissample.sync.model.SyncChange;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=29,application=android.app.Application.class)
public class CollaborationRobolectricTest {
    private static okhttp3.Interceptor transport;
    public static class TestActivity extends CrossDeviceActivity {
        @Override protected AttendanceSessionRepository createStaffRepository(String subject,Bundle identity){return new AttendanceSessionRepository(this,subject,identity,transport);}
    }
    private Context c;private DatabaseHelper helper;private AndroidSyncPrefs prefs;
    @Before public void setup(){
        c=RuntimeEnvironment.getApplication();com.iritech.irissample.database.face.FaceDatabase.closeInstance();DatabaseHelper.resetInstance();c.deleteDatabase("attendance.db");
        c.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();AccessPolicy.signOut();AuthorizedTestSession.start(c);helper=DatabaseHelper.getInstance(c);prefs=new AndroidSyncPrefs(c);
        helper.applyRemote(()->{helper.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name,instructor_id) VALUES('QA','Synthetic','policy-fixture')");helper.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name,uuid) VALUES('S1','Original','student-source')");helper.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','QA')");});
    }
    private int count(String table){try(var r=helper.getReadableDatabase().rawQuery("SELECT count(*) FROM "+table,null)){assertTrue(r.moveToFirst());return r.getInt(0);}}
    private void server(){prefs.setServerMode(true);prefs.setServerUrl("http://127.0.0.1:5000/");prefs.setServerAccountId("policy-fixture");prefs.setScopeSignature("synthetic");prefs.setAuthToken("synthetic-access");}
    @Test public void immutableOutboxBaseSurvivesLaterServerSnapshotAndDeleteCleansOnlyItsBase(){
        SyncChange remote=new SyncChange("remote","student-source","students","UPDATE",new JsonParser().parse("{\"full_name\":\"Original\"}").getAsJsonObject(),1);remote.setSeq(42L);SyncVersionStore.remember(helper.getWritableDatabase(),remote);
        helper.getWritableDatabase().execSQL("UPDATE students SET full_name='Local change' WHERE student_id='S1'");
        SQLiteSyncRepository repo=new SQLiteSyncRepository(c);var changes=repo.getPendingChanges(50);assertFalse(changes.isEmpty());String id=changes.get(0).getChangeId();assertEquals(Long.valueOf(42),changes.get(0).getExpectedSeq());
        remote.setSeq(43L);SyncVersionStore.remember(helper.getWritableDatabase(),remote);assertEquals(42,SyncVersionStore.base(helper.getReadableDatabase(),id));
        repo.markSynced(Collections.singletonList(id));assertEquals(-1,SyncVersionStore.base(helper.getReadableDatabase(),id));
    }
    @Test public void groupCaptureIsAtomicWithLocalRecordAndOnlyFreshSourcesAreAvailable(){
        GroupFaceRepository repo=new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c));
        assertTrue(repo.recordVerified("S1","KIOSK_FACE"));assertEquals(1,count("checkin_history"));assertEquals(1,count("local_face_sources"));
        assertFalse(repo.recordVerified("S1"));assertEquals(1,count("local_face_sources"));
        server();JsonArray available=LocalAttendanceBridge.available(c,"QA");assertEquals(1,available.size());assertEquals("KIOSK_FACE",available.get(0).getAsJsonObject().get("source_kind").getAsString());
    }
    @Test public void sourceFailureRollsBackAttendanceAndManualAttendanceIsNotFaceSource(){
        helper.getWritableDatabase().execSQL("CREATE TRIGGER synthetic_source_failure BEFORE INSERT ON local_face_sources BEGIN SELECT RAISE(ABORT,'Synthetic failure'); END");
        GroupFaceRepository repo=new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c));assertThrows(RuntimeException.class,()->repo.recordVerified("S1"));assertEquals(0,count("checkin_history"));
        helper.getWritableDatabase().execSQL("DROP TRIGGER synthetic_source_failure");assertTrue(AttendanceRecorder.record(c,"S1","QA"));assertEquals(0,count("local_face_sources"));
    }
    @Test public void explicitBindingIsScopedAndPreventsSourceReuse(){
        new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c)).recordVerified("S1");server();
        AttendanceSessionRepository repo=new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c));
        AttendanceSessionRepository.Session session=new AttendanceSessionRepository.Session();session.subject_id="QA";session.session_id=UUID.randomUUID().toString();session.state="OPEN";session.version=1;
        JsonArray available=LocalAttendanceBridge.available(c,"QA");assertEquals(1,available.size());
        LocalAttendanceBridge.bind(c,repo,session,available);assertEquals(0,LocalAttendanceBridge.available(c,"QA").size());assertEquals(1,count("local_face_bindings"));
        assertThrows(IllegalStateException.class,()->LocalAttendanceBridge.bind(c,repo,session,available));
        AccessPolicy.signOut();assertThrows(SecurityException.class,()->LocalAttendanceBridge.available(c,"QA"));
    }
    @Test public void mergeKeepsOtherQueuedFieldsAndRejectsNewEditsWhileRequestInFlight(){
        server();JsonObject p=new JsonParser().parse("{\"full_name\":\"Original\",\"email\":null,\"phone\":null}").getAsJsonObject();SyncChange remote=new SyncChange("x","student-source","students","UPDATE",p,1);remote.setSeq(12L);SyncVersionStore.remember(helper.getWritableDatabase(),remote);
        helper.getWritableDatabase().execSQL("UPDATE students SET full_name='Local' WHERE student_id='S1'");
        var edit=StudentConflictMerge.read(c,"QA","S1");assertTrue(StudentConflictMerge.unchanged(c,edit));
        JsonObject response=new JsonObject();response.addProperty("student_id","S1");response.addProperty("uuid","student-source");response.addProperty("seq",13);p.addProperty("full_name","Merged");response.add("fields",p);
        AttendanceSessionRepository repo=new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c));StudentConflictMerge.apply(c,repo,edit,response);
        assertTrue(count("sync_outbox")>0);for(var change:new SQLiteSyncRepository(c).getPendingChanges(50))assertEquals(Long.valueOf(13),change.getExpectedSeq());
        var next=StudentConflictMerge.read(c,"QA","S1");helper.getWritableDatabase().execSQL("UPDATE students SET full_name='New edit' WHERE student_id='S1'");
        assertFalse(StudentConflictMerge.unchanged(c,next));assertThrows(SecurityException.class,()->StudentConflictMerge.apply(c,repo,next,response));
    }
    @After public void cleanup(){AccessPolicy.signOut();com.iritech.irissample.database.face.FaceDatabase.closeInstance();DatabaseHelper.resetInstance();}
    private AttendanceSessionRepository.Session routeSession(long delta){
        long now=System.currentTimeMillis()+delta;java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));
        var s=new AttendanceSessionRepository.Session();s.subject_id="QA";s.session_id=UUID.randomUUID().toString();s.state="OPEN";s.version=3;s.starts_at=f.format(new Date(now-60_000));s.ends_at=f.format(new Date(now+3_600_000));s.opened_at=f.format(new Date(now-120_000));return s;
    }
    @Test public void futureRouteBindsFreshLocalCapturesAndFreezesChosenOnlineSession(){
        server();var repo=new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c));var s=routeSession(0);LocalAttendanceBridge.route(c,repo,s,true);
        prefs.setServerMode(false);assertTrue(new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c)).recordVerified("S1"));assertEquals(1,count("local_face_bindings"));
        try(var row=helper.getReadableDatabase().rawQuery("SELECT session_id,body,state FROM local_face_bindings",null)){assertTrue(row.moveToFirst());assertEquals(s.session_id,row.getString(0));assertEquals(3,new JsonParser().parse(row.getString(1)).getAsJsonObject().get("expected_session_version").getAsInt());assertEquals("PENDING",row.getString(2));}
        server();assertEquals(0,LocalAttendanceBridge.available(c,"QA").size());
    }
    @Test public void stoppedFutureRoutePreservesLocalSuccessWithoutQueuingIt(){
        server();var repo=new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c));var s=routeSession(0);LocalAttendanceBridge.route(c,repo,s,true);LocalAttendanceBridge.route(c,repo,s,false);
        prefs.setServerMode(false);assertTrue(new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c)).recordVerified("S1"));assertEquals(1,count("local_face_sources"));assertEquals(0,count("local_face_bindings"));
    }
    @Test public void expiredFutureRouteNeverGuessesAnotherSession(){
        server();var repo=new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c));LocalAttendanceBridge.route(c,repo,routeSession(-2*3_600_000),true);
        prefs.setServerMode(false);assertTrue(new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c)).recordVerified("S1"));assertEquals(0,count("local_face_bindings"));
    }
    @Test public void actualTeacherUiReviewsExceptionWithPinnedVersionsAndManualStatus() throws Exception {
        server();String request=UUID.randomUUID().toString(),session=UUID.randomUUID().toString();final String[] sent={null};final boolean[] approved={false};
        transport=chain->{String path=chain.request().url().encodedPath();String json;
            if(path.endsWith("/decision")){okio.Buffer body=new okio.Buffer();chain.request().body().writeTo(body);sent[0]=body.readUtf8();approved[0]=true;json="{\"request_id\":\""+request+"\"}";}
            else if(path.endsWith("/results"))json="{\"session\":{\"session_id\":\""+session+"\",\"subject_id\":\"QA\",\"version\":3,\"state\":\"OPEN\"},\"results\":[{\"student_id\":\"S1\",\"result\":null}]}";
            else json="{\"items\":[{\"request_id\":\""+request+"\",\"session_id\":\""+session+"\",\"student_id\":\"S1\",\"subject_id\":\"QA\",\"kind\":\"ATTENDANCE\",\"reason\":\"Synthetic evidence reason\",\"status\":\""+(approved[0]?"APPROVED":"PENDING")+"\"}],\"has_more\":false}";
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("Synthetic").body(okhttp3.ResponseBody.create(okhttp3.MediaType.parse("application/json"),json)).build();
        };
        var controller=Robolectric.buildActivity(TestActivity.class,CrossDeviceActivity.intent(c,"QA").setClass(c,TestActivity.class)).create().start().resume();
        try {
            TestActivity activity=controller.get();findButton(activity.getWindow().getDecorView(),c.getString(R.string.cross_reviews)).performClick();
            await(()->findButton(activity.getWindow().getDecorView(),c.getString(R.string.cross_decide))!=null);
            findButton(activity.getWindow().getDecorView(),c.getString(R.string.cross_decide)).performClick();
            await(()->org.robolectric.shadows.ShadowDialog.getLatestDialog()!=null&&org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
            var dialog=(androidx.appcompat.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
            findInput(dialog.getWindow().getDecorView()).setText("Synthetic evidence was reviewed");dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();
            await(()->sent[0]!=null);JsonObject body=new JsonParser().parse(sent[0]).getAsJsonObject();assertEquals(3,body.get("expected_session_version").getAsInt());assertEquals(0,body.get("expected_result_version").getAsInt());assertEquals("ON_TIME",body.get("status").getAsString());assertEquals("APPROVED",body.get("decision").getAsString());
        }finally{controller.pause().stop().destroy();}
    }
    private static Button findButton(View v,String label){if(v instanceof Button&&label.contentEquals(((Button)v).getText()))return (Button)v;if(v instanceof ViewGroup){var g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){Button b=findButton(g.getChildAt(i),label);if(b!=null)return b;}}return null;}
    @Test public void pendingImportNeedsCapabilityAndExactReceiptBeforeMarkingSynced(){
        new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c)).recordVerified("S1");server();var session=routeSession(0);
        var repo=new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c));LocalAttendanceBridge.bind(c,repo,session,LocalAttendanceBridge.available(c,"QA"));
        final boolean[] ready={false},correct={false};List<String> posts=new ArrayList<>();
        okhttp3.Interceptor wire=chain->{String response;
            if(chain.request().url().encodedPath().endsWith("capabilities"))response="{\"contract\":\"IRIAEGIS_SYNC_REVISION_V1\",\"enabled\":"+ready[0]+"}";
            else {okio.Buffer raw=new okio.Buffer();chain.request().body().writeTo(raw);posts.add(raw.readUtf8());JsonObject body=new JsonParser().parse(posts.get(posts.size()-1)).getAsJsonObject();JsonArray ids=new JsonArray();for(JsonElement r:body.getAsJsonArray("records"))ids.add(r.getAsJsonObject().get("source_event_id"));
                JsonObject receipt=new JsonObject();receipt.addProperty("event_id",correct[0]?body.get("event_id").getAsString():UUID.randomUUID().toString());receipt.addProperty("session_id",session.session_id);receipt.add("source_event_ids",ids);response=receipt.toString();}
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("Synthetic").body(okhttp3.ResponseBody.create(okhttp3.MediaType.parse("application/json"),response)).build();};
        LocalAttendanceBridge.RepositoryFactory factory=s->new AttendanceSessionRepository(c,s,AttendanceSessionRepository.identity(c),wire);
        assertFalse(LocalAttendanceBridge.drain(c,factory));assertTrue(posts.isEmpty());ready[0]=true;
        assertFalse(LocalAttendanceBridge.drain(c,factory));assertEquals(1,posts.size());correct[0]=true;assertTrue(LocalAttendanceBridge.drain(c,factory));assertEquals(posts.get(0),posts.get(1));
        try(var r=helper.getReadableDatabase().rawQuery("SELECT state FROM local_face_bindings",null)){assertTrue(r.moveToFirst());assertEquals("SYNCED",r.getString(0));}
    }
    @Test public void bindingRejectsSessionFromAnotherCourseEvenWithAuthorizedRepository(){
        server();var repo=new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c));var session=routeSession(0);session.subject_id="OTHER";
        assertThrows(SecurityException.class,()->LocalAttendanceBridge.route(c,repo,session,true));assertThrows(SecurityException.class,()->LocalAttendanceBridge.bind(c,repo,session,new JsonArray()));
    }
    @Test public void profileEditsAndMergedRetriesNeverUploadInheritedCachedBiometrics(){
        server();helper.applyRemote(()->helper.getWritableDatabase().execSQL("UPDATE students SET embedding=X'01020304',photo_path='synthetic-inherited-avatar' WHERE student_id='S1'"));
        helper.getWritableDatabase().execSQL("UPDATE students SET full_name='Local profile' WHERE student_id='S1'");
        var changes=new SQLiteSyncRepository(c).getPendingChanges(50);assertFalse(changes.isEmpty());
        for(var change:changes){assertTrue(change.getPayload().has("full_name"));assertFalse(change.getPayload().has("photo_base64"));assertFalse(change.getPayload().has("face_embedding"));assertFalse(change.getPayload().has("checkin_password"));assertFalse(change.getPayload().has("photo_path"));}
        var edit=StudentConflictMerge.read(c,"QA","S1");var response=new JsonObject();response.addProperty("student_id","S1");response.addProperty("uuid","student-source");response.addProperty("seq",88);JsonObject fields=edit.local.deepCopy();fields.addProperty("full_name","Reviewed profile");response.add("fields",fields);
        StudentConflictMerge.apply(c,new AttendanceSessionRepository(c,"QA",AttendanceSessionRepository.identity(c)),edit,response);
        for(var change:new SQLiteSyncRepository(c).getPendingChanges(50)){assertEquals("Reviewed profile",change.getPayload().get("full_name").getAsString());assertFalse(change.getPayload().has("photo_path"));assertFalse(change.getPayload().has("face_embedding"));}
    }
    @Test public void protectedPhotoChangeAndLegacyUntrackedRowsCannotBeRebasedByProfileMerge(){
        server();helper.getWritableDatabase().execSQL("UPDATE students SET photo_path='synthetic-new-avatar' WHERE student_id='S1'");
        int before=count("sync_outbox");assertTrue(before>0);assertThrows(IllegalStateException.class,()->StudentConflictMerge.read(c,"QA","S1"));assertEquals(before,count("sync_outbox"));
        helper.getWritableDatabase().execSQL("UPDATE sync_student_bases SET profile_tracked=0");assertThrows(IllegalStateException.class,()->StudentConflictMerge.read(c,"QA","S1"));assertEquals(before,count("sync_outbox"));
    }
    private static EditText findInput(View v){if(v instanceof EditText)return (EditText)v;if(v instanceof ViewGroup){var g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){EditText e=findInput(g.getChildAt(i));if(e!=null)return e;}}return null;}
    private static void await(java.util.function.BooleanSupplier condition)throws Exception{long end=System.currentTimeMillis()+8000;while(System.currentTimeMillis()<end){Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();if(condition.getAsBoolean())return;Thread.sleep(10);}fail("Timed out waiting for headless UI callback");}
}
