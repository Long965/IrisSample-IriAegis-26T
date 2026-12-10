package com.iritech.irissample;

import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.ImageView;
import com.google.gson.Gson;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=29,application=android.app.Application.class)
public class TeacherQrRobolectricTest {
    private static Interceptor transport;private Context context;private ActivityController<TestActivity> controller;
    private volatile int requests,tickets;private volatile boolean enabled=true,wrongTicket,failTickets;
    public static class TestActivity extends TeacherQrActivity {
        @Override protected AttendanceSessionRepository createRepository(String subject,Bundle identity){return new AttendanceSessionRepository(this,subject,identity,transport);}
    }
    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();StudentSession.clear();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();AccessPolicy.signOut();AuthorizedTestSession.start(context);
        DatabaseHelper db=DatabaseHelper.getInstance(context);db.createSubject("C","Synthetic",null,db.getAdminIdByEmail(AccessPolicy.email()),null);
        var prefs=new AndroidSyncPrefs(context);prefs.setServerMode(true);prefs.setServerUrl("http://127.0.0.1:5000/");prefs.setServerAccountId("SYNTHETIC-ACTOR");
        prefs.setScopeSignature("synthetic-scope");prefs.setAuthToken("synthetic-token");
        transport=chain->{requests++;assertEquals("Bearer synthetic-token",chain.request().header("Authorization"));String json;
            if(chain.request().url().encodedPath().endsWith("/capabilities")){
                var c=new DynamicQrProtocol.Capabilities();c.enabled=enabled;c.protocol=DynamicQrProtocol.PROTOCOL;c.capture_contract=DynamicQrProtocol.CAPTURE;c.verification_contract=DynamicQrProtocol.VERIFICATION;c.context_contract=AttendanceContextPolicy.CONTRACT;json=new Gson().toJson(c);
            }else{
                tickets++;assertEquals("/api/v1/subjects/C/sessions/S/qr/tickets",chain.request().url().encodedPath());
                okio.Buffer buffer=new okio.Buffer();chain.request().body().writeTo(buffer);assertTrue(buffer.readUtf8().contains("\"expected_session_version\":3"));
                var t=new DynamicQrProtocol.Ticket();t.protocol=DynamicQrProtocol.PROTOCOL;t.subject_id=wrongTicket?"OTHER":"C";t.session_id="S";t.session_version=3;
                t.ticket="a".repeat(64);t.server_time_ms=100000;t.expires_at_ms=120000;json=new Gson().toJson(t);
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(failTickets?503:200).message("fixture")
                    .body(ResponseBody.create(MediaType.parse("application/json"),json)).build();
        };
    }
    private void launch(){var row=new AttendanceSessionRepository.Session();row.subject_id="C";row.session_id="S";row.version=3;row.state="OPEN";
        Intent intent=TeacherQrActivity.intent(context,"C",row);intent.setClass(context,TestActivity.class);
        controller=Robolectric.buildActivity(TestActivity.class,intent).setup();}
    private void until(BooleanSupplier done)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);do{
        Shadows.shadowOf(Looper.getMainLooper()).idle();if(done.getAsBoolean())return;Thread.sleep(10);
    }while(System.nanoTime()<end);fail("Teacher QR mock timed out");}
    private ImageView qr(){return image(controller.get().getWindow().getDecorView());}
    private ImageView image(View v){if(v instanceof ImageView&&context.getString(R.string.qr_teacher_title).contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return(ImageView)v;
        if(v instanceof ViewGroup){var group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++){var found=image(group.getChildAt(i));if(found!=null)return found;}}return null;}
    @Test public void disabledCapabilitiesNeverIssueOrDisplayQr()throws Exception{enabled=false;launch();until(()->requests==1);Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals(0,tickets);assertNull(qr().getDrawable());}
    @Test public void issuedQrClearsOnPauseAndNewTicketOnResume()throws Exception{
        launch();until(()->qr().getDrawable()!=null);assertTrue((controller.get().getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0);
        controller.pause();assertNull(qr().getDrawable());assertEquals(0,controller.get().getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        controller.resume();until(()->tickets>=2&&qr().getDrawable()!=null);
    }
    @Test public void wrongCourseTicketIsNeverDisplayed()throws Exception{wrongTicket=true;launch();until(()->tickets==1);Thread.sleep(30);Shadows.shadowOf(Looper.getMainLooper()).idle();assertNull(qr().getDrawable());}
    @Test public void revocationClearsVisibleQrOnNextTick()throws Exception{
        launch();until(()->qr().getDrawable()!=null);AccessPolicy.signOut();Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));assertNull(qr().getDrawable());
    }
    @Test public void expiredTicketIsHiddenWhileReplacementFails()throws Exception{
        launch();until(()->qr().getDrawable()!=null);failTickets=true;
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(21));
        until(()->tickets>=2);assertNull(qr().getDrawable());
    }
    @After public void cleanup(){if(controller!=null)controller.pause().stop().destroy();AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");transport=null;}
}
