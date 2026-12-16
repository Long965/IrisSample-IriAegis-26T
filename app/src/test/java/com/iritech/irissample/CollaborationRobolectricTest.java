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
        SQLiteSyncRepository repo=new SQLiteSyncRepository(c);var changes=repo.getPendingChanges(50);assertFalse(changes.isEmpty());String id=changes.get(0).getChangeId();assertNull(changes.get(0).getExpectedSeq());
        remote.setSeq(43L);SyncVersionStore.remember(helper.getWritableDatabase(),remote);assertEquals(42,SyncVersionStore.base(helper.getReadableDatabase(),id));
        repo.markSynced(Collections.singletonList(id));assertEquals(-1,SyncVersionStore.base(helper.getReadableDatabase(),id));
    }
    @Test public void groupCaptureRecordsEachStudentOnce(){
        GroupFaceRepository repo=new GroupFaceRepository(c,"QA",ExistingStudentEnrollmentRepository.identity(c));
        assertTrue(repo.recordVerified("S1","KIOSK_FACE"));assertEquals(1,count("checkin_history"));
        assertFalse(repo.recordVerified("S1"));
        
    }
    @After public void cleanup(){AccessPolicy.signOut();com.iritech.irissample.database.face.FaceDatabase.closeInstance();DatabaseHelper.resetInstance();}
    @Test public void profileEditsAndMergedRetriesNeverUploadInheritedCachedBiometrics(){
        server();helper.applyRemote(()->helper.getWritableDatabase().execSQL("UPDATE students SET embedding=X'01020304',photo_path='synthetic-inherited-avatar' WHERE student_id='S1'"));
        helper.getWritableDatabase().execSQL("UPDATE students SET full_name='Local profile' WHERE student_id='S1'");
        var changes=new SQLiteSyncRepository(c).getPendingChanges(50);assertFalse(changes.isEmpty());
        for(var change:changes){assertTrue(change.getPayload().has("full_name"));assertFalse(change.getPayload().has("photo_base64"));assertFalse(change.getPayload().has("face_embedding"));assertFalse(change.getPayload().has("checkin_password"));assertFalse(change.getPayload().has("photo_path"));}
    }
}
