package com.iritech.irissample;
import android.content.Context;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;
/** Synthetic DB transactions only, no camera/models/device/backend. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=29,application=android.app.Application.class)
public class LiveGroupRobolectricTest {
    Context c;DatabaseHelper db;GroupFaceRepository repository;
    @Before public void setup(){c=RuntimeEnvironment.getApplication();AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();c.deleteDatabase("attendance.db");c.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();
        db=DatabaseHelper.getInstance(c);AuthorizedTestSession.start(c);db.createSubject("A","Synthetic",null,db.getAdminIdByEmail(AccessPolicy.email()),null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Synthetic 1'),('S2','Synthetic 2')");db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','A'),('S2','A')");
        repository=new GroupFaceRepository(c,"A",ExistingStudentEnrollmentRepository.identity(c));}
    @After public void cleanup(){AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();c.deleteDatabase("attendance.db");}
    int count(){try(var r=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM checkin_history",null)){r.moveToFirst();return r.getInt(0);}}
    @Test public void groupCommitsExactlyOnceAndDuplicateAbortsNewRows(){assertTrue(LiveGroupRecorder.record(c,repository,Arrays.asList("S1","S2")));assertEquals(2,count());assertFalse(LiveGroupRecorder.record(c,repository,Arrays.asList("S1","S2")));assertEquals(2,count());}
    @Test public void laterDuplicateRollsBackEarlierNewStudent(){assertTrue(repository.recordVerified("S2"));assertFalse(LiveGroupRecorder.record(c,repository,Arrays.asList("S1","S2")));assertEquals(1,count());}
    @Test public void revokedEnrollmentOrLifecycleRollsBackEntireGroup(){db.getWritableDatabase().execSQL("DELETE FROM enrollments WHERE student_id='S2'");assertFalse(LiveGroupRecorder.record(c,repository,Arrays.asList("S1","S2")));assertEquals(0,count());
        final int[] calls={0};assertFalse(LiveGroupRecorder.record(c,repository,Arrays.asList("S1"),()->++calls[0]<3));assertEquals(0,count());}
    @Test public void screenWithoutIdentityFinishesBeforeOpeningCamera(){try(var a=Robolectric.buildActivity(LiveGroupActivity.class).create()){assertTrue(a.get().isFinishing());}}
    @Test public void fallbackRejectsWrongIdentityPhotoOnlyAndCancelledResults(){
        android.content.Intent result=new android.content.Intent().putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED,true)
                .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,"S1");
        assertTrue(LiveGroupActivity.validIndividualResult("S1",android.app.Activity.RESULT_OK,result));
        assertFalse(LiveGroupActivity.validIndividualResult("S2",android.app.Activity.RESULT_OK,result));
        assertFalse(LiveGroupActivity.validIndividualResult(null,android.app.Activity.RESULT_OK,result));
        assertFalse(LiveGroupActivity.validIndividualResult("S1",android.app.Activity.RESULT_CANCELED,result));
        result.putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH,"synthetic");
        assertFalse(LiveGroupActivity.validIndividualResult("S1",android.app.Activity.RESULT_OK,result));
    }
    private Object field(Object target,String name)throws Exception{var f=LiveGroupActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private void set(Object target,String name,Object value)throws Exception{var f=LiveGroupActivity.class.getDeclaredField(name);f.setAccessible(true);f.set(target,value);}
    /** Keeps a synthetic passed student visible while the screen clock advances. */
    private void show(LiveGroupActivity screen,String id,long millis)throws Exception{
        LiveGroupReadyList list=((LiveGroupFaceTracker)field(screen,"identities")).ready;
        for(long passed=0;passed<millis;passed+=250){
            long now=android.os.SystemClock.elapsedRealtime();list.observe(id,"Synthetic",true,now);set(screen,"readyEntries",list.snapshot(now));
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250));
        }
    }
    private void settle(LiveGroupActivity screen)throws Exception{
        ((java.util.concurrent.ExecutorService)field(screen,"worker")).submit(()->{}).get();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }
    @Test public void automaticModeWaitsBeforeSavingAndSkipsAlreadyRecorded()throws Exception{
        try(var a=Robolectric.buildActivity(LiveGroupActivity.class,LiveGroupActivity.intent(c,"A")).setup()){
            LiveGroupActivity screen=a.get();settle(screen);set(screen,"autoMode",true);
            show(screen,"S1",LiveGroupActivity.AUTO_WAIT_MS-500);settle(screen);assertEquals(0,count());
            show(screen,"S1",1000);settle(screen);assertEquals(1,count());
            assertTrue(repository.recordedToday("S1"));assertFalse(repository.recordedToday("S2"));
        }
    }
    @Test public void cancelledOrDepartedStudentIsNotSavedAutomatically()throws Exception{
        try(var a=Robolectric.buildActivity(LiveGroupActivity.class,LiveGroupActivity.intent(c,"A")).setup()){
            LiveGroupActivity screen=a.get();settle(screen);set(screen,"autoMode",true);
            show(screen,"S1",1000);
            // Tapping the name cancels that student.
            ((android.widget.LinearLayout)field(screen,"readyRows")).getChildAt(0).performClick();
            show(screen,"S1",LiveGroupActivity.AUTO_WAIT_MS+1000);settle(screen);
            show(screen,"S2",1000);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(LiveGroupActivity.AUTO_WAIT_MS*2));
            settle(screen);assertEquals(0,count());
        }
    }
    @Test public void overlayMappingHandlesUprightPreviewAndMirror(){
        android.graphics.Rect b=new android.graphics.Rect(10,20,30,60);
        assertEquals(new android.graphics.RectF(20,60,60,180),GroupFaceOverlayView.map(b,100,200,200,600,false));
        assertEquals(new android.graphics.RectF(140,60,180,180),GroupFaceOverlayView.map(b,100,200,200,600,true));
    }
}
