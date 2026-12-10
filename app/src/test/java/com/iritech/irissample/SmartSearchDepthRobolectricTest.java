package com.iritech.irissample;

import android.content.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Actual assistant UI -> explicit protected destination, synthetic Local DB only. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=29,application=android.app.Application.class)
public class SmartSearchDepthRobolectricTest {
    private android.content.Context context;private DatabaseHelper db;private ActivityController<SmartSearchActivity> controller;
    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();StudentSession.clear();AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();db=DatabaseHelper.getInstance(context);AuthorizedTestSession.start(context);
        String owner=db.getAdminIdByEmail(AccessPolicy.email());db.createSubject("A","Android",null,owner,null);db.createSubject("B","Android",null,owner,null);
        controller=Robolectric.buildActivity(SmartSearchActivity.class,SmartSearchActivity.intent(context)).setup();
    }
    @After public void cleanup(){controller.pause().stop().destroy();AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");}
    private Button button(View view,String text){
        if(view instanceof Button&&((Button)view).getText().toString().equals(text))return (Button)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){Button b=button(((ViewGroup)view).getChildAt(i),text);if(b!=null)return b;}
        return null;
    }
    private Button waitButton(String text)throws Exception{
        long end=System.currentTimeMillis()+10000;
        while(System.currentTimeMillis()<end){Shadows.shadowOf(Looper.getMainLooper()).idle();Button b=button(controller.get().getWindow().getDecorView(),text);if(b!=null)return b;Thread.sleep(15);}
        throw new AssertionError("Expected synthetic UI button: "+text);
    }
    private void requestPdf()throws Exception{
        waitButton(context.getString(R.string.search_open,context.getString(R.string.search_profile)));
        ((EditText)controller.get().findViewById(R.id.smartSearchQuery)).setText("Xuất PDF môn Android tuần này");
        waitButton(context.getString(R.string.assistant_submit)).performClick();
    }
    private boolean hasText(View view,String text){
        if(view instanceof TextView&&((TextView)view).getText().toString().equals(text))return true;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasText(((ViewGroup)view).getChildAt(i),text))return true;
        return false;
    }
    @Test public void ambiguousCourseNeedsExplicitChoiceThenCarriesDateRange()throws Exception{
        requestPdf();Button first=waitButton("Android · A");assertNotNull(waitButton("Android · B"));
        assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivity());first.performClick();
        Intent target=null;long end=System.currentTimeMillis()+10000;
        while(target==null&&System.currentTimeMillis()<end){Shadows.shadowOf(Looper.getMainLooper()).idle();target=Shadows.shadowOf(controller.get()).getNextStartedActivity();Thread.sleep(15);}
        assertNotNull(target);assertEquals(AttendancePdfActivity.class.getName(),target.getComponent().getClassName());
        assertEquals("A",target.getStringExtra("subject_id"));assertNotNull(target.getStringExtra("assistant_from"));assertNotNull(target.getStringExtra("assistant_to"));
    }
    @Test public void deletedCourseAfterSuggestionCannotNavigate()throws Exception{
        requestPdf();Button first=waitButton("Android · A");db.getWritableDatabase().execSQL("DELETE FROM subjects WHERE subject_id='A'");first.performClick();
        long end=System.currentTimeMillis()+10000;
        while(System.currentTimeMillis()<end&&!hasText(controller.get().getWindow().getDecorView(),context.getString(R.string.assistant_target_unavailable))){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);}
        assertTrue(hasText(controller.get().getWindow().getDecorView(),context.getString(R.string.assistant_target_unavailable)));
        assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivity());
    }
}
