package com.iritech.irissample;

import android.app.Application;
import android.content.*;
import android.graphics.Bitmap;
import android.os.Looper;
import com.google.gson.*;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

/** Intercepted transport + synthetic image. No actual face/liveness/server/device acceptance. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=29,application=Application.class)
public class StudentQrRobolectricTest {
    private Application app;private StudentQrModel model;private OkHttpClient client;
    private volatile boolean enabled=true,wrongStudent,wrongReceipt,failFirstUpload,missingPolicy,gpsRequired;
    private volatile int status=200,posts,uploads;private volatile String event;
    private final List<byte[]> uploadBodies=new ArrayList<>();private final List<String> paths=new ArrayList<>();
    private final Gson gson=new Gson();
    @Before public void setup(){
        app=RuntimeEnvironment.getApplication();StudentSession.clear();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();app.deleteDatabase("attendance.db");
        app.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();AccessPolicy.clearSession(app);
        var prefs=new AndroidSyncPrefs(app);prefs.setServerMode(true);prefs.setServerUrl("http://127.0.0.1:5000/");
        var identity=new StudentIdentity();identity.accountId="A1";identity.studentId="OWN";identity.email="own@example.invalid";identity.role="STUDENT";identity.fullName="Synthetic";
        StudentSession.login(app,identity,"synthetic-access","synthetic-refresh",()->true);
        client=new OkHttpClient.Builder().retryOnConnectionFailure(false).addInterceptor(chain->{
            String path=chain.request().url().encodedPath();synchronized(paths){paths.add(path);}String json;
            if(path.endsWith("/capabilities")){json="{\"enabled\":"+enabled+",\"protocol\":\""+DynamicQrProtocol.PROTOCOL+"\",\"capture_contract\":\""+DynamicQrProtocol.CAPTURE+"\",\"verification_contract\":\""+DynamicQrProtocol.VERIFICATION+"\",\"context_contract\":\""+AttendanceContextPolicy.CONTRACT+"\"}";}
            else if(path.endsWith("/prepare")){
                posts++;okio.Buffer buffer=new okio.Buffer();chain.request().body().writeTo(buffer);event=new JsonParser().parse(buffer.readUtf8()).getAsJsonObject().get("client_event_id").getAsString();
                var e=new DynamicQrProtocol.Exchange();e.protocol=DynamicQrProtocol.PROTOCOL;e.verification_contract=DynamicQrProtocol.VERIFICATION;
                e.student_id=wrongStudent?"OTHER":"OWN";e.subject_id="C";e.session_id="S";e.exchange_id="aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";e.client_event_id=event;
                e.server_time_ms=100000;e.expires_at_ms=220000;json=gson.toJson(e);
                if(!missingPolicy){e.context_policy=new AttendanceContextPolicy.RemotePolicy();e.context_policy.contract=AttendanceContextPolicy.CONTRACT;e.context_policy.bssids=new ArrayList<>();e.context_policy.mode=gpsRequired?AttendanceContextPolicy.Mode.GPS:AttendanceContextPolicy.Mode.OFF;
                    e.context_policy.lat=10.0;e.context_policy.lon=106.0;e.context_policy.radius_m=100.0;e.context_policy.version=3;}
                json=gson.toJson(e);
            }else{
                posts++;uploads++;okio.Buffer buffer=new okio.Buffer();chain.request().body().writeTo(buffer);synchronized(uploadBodies){uploadBodies.add(buffer.readByteArray());}
                if(failFirstUpload&&uploads==1)throw new IOException("Synthetic lost response");
                var r=new DynamicQrProtocol.Receipt();r.protocol=DynamicQrProtocol.PROTOCOL;r.verification_contract=DynamicQrProtocol.VERIFICATION;
                r.student_id=wrongReceipt?"OTHER":"OWN";r.subject_id="C";r.session_id="S";r.exchange_id="aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
                r.client_event_id=event;r.recorded=true;r.method="QR_FACE";r.status="ON_TIME";json=gson.toJson(r);
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                    .body(ResponseBody.create(MediaType.parse("application/json"),json)).build();
        }).build();
        DynamicQrApi api=new Retrofit.Builder().baseUrl("http://127.0.0.1:5000/").client(client)
                .callbackExecutor(r->new android.os.Handler(Looper.getMainLooper()).post(r)).addConverterFactory(GsonConverterFactory.create()).build().create(DynamicQrApi.class);
        model=new StudentQrModel(app,StudentSession.current(app),api);
    }
    private void until(BooleanSupplier done)throws Exception{long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
        do{Shadows.shadowOf(Looper.getMainLooper()).idle();if(done.getAsBoolean())return;Thread.sleep(10);}while(System.nanoTime()<end);fail("QR mock response timed out");}
    private void ready()throws Exception{model.checkCapabilities();until(()->model.state.getValue()!=StudentQrModel.Phase.CHECKING);assertEquals(StudentQrModel.Phase.READY,model.state.getValue());}
    private void prepare()throws Exception{ready();model.prepare(DynamicQrProtocol.PREFIX+"a".repeat(32));until(()->model.state.getValue()!=StudentQrModel.Phase.PREPARING);}
    private String photo()throws Exception{Bitmap b=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);try{return QrPhotoEvidence.stage(app,b);}finally{b.recycle();}}
    @Test public void unavailableBackendDoesNotPrepareCaptureOrSubmit()throws Exception{
        enabled=false;model.checkCapabilities();until(()->model.state.getValue()!=StudentQrModel.Phase.CHECKING);assertEquals(StudentQrModel.Phase.UNAVAILABLE,model.state.getValue());
        model.prepare(DynamicQrProtocol.PREFIX+"a".repeat(32));assertFalse(model.capture());assertEquals(0,posts);
    }
    @Test public void missingEndpointsFailClosed()throws Exception{
        status=404;model.checkCapabilities();until(()->model.state.getValue()!=StudentQrModel.Phase.CHECKING);assertEquals(StudentQrModel.Phase.UNAVAILABLE,model.state.getValue());assertEquals(0,posts);
    }
    @Test public void mismatchedExchangeStudentCannotStartCapture()throws Exception{
        wrongStudent=true;prepare();assertEquals(StudentQrModel.Phase.ERROR,model.state.getValue());assertNull(model.exchange());assertFalse(model.capture());assertEquals(0,uploads);
    }
    @Test public void captureCancellationNeverSubmits()throws Exception{
        prepare();assertTrue(model.capture());model.captureCancelled();assertEquals(0,uploads);assertNull(model.exchange());
    }
    @Test public void serverReceiptRequiredAndOnlyOwnEndpointsUsed()throws Exception{
        prepare();assertEquals(StudentQrModel.Phase.CAPTURE,model.state.getValue());assertEquals(0,uploads);
        assertTrue(model.capture());String path=photo();model.captured("OWN",path);until(()->model.state.getValue()!=StudentQrModel.Phase.UPLOADING);
        assertEquals(StudentQrModel.Phase.SUCCESS,model.state.getValue());assertFalse(new File(path).exists());assertEquals(1,uploads);
        synchronized(paths){assertTrue(paths.stream().allMatch(p->p.equals("/api/v1/attendance/qr/capabilities")||p.startsWith("/api/v1/student/me/qr-check-ins")));}
        String body=new String(uploadBodies.get(0),java.nio.charset.StandardCharsets.ISO_8859_1);assertFalse(body.contains("liveness_passed"));assertFalse(body.contains("face_matched"));
        assertFalse(body.contains("embedding"));assertTrue(body.contains(DynamicQrProtocol.CAPTURE));
        assertTrue(body.contains("name=\"context\""));assertTrue(body.contains("\"policy_version\":3"));
    }
    @Test public void ambiguousRetryRetainsEventAndPhotoPayload()throws Exception{
        failFirstUpload=true;prepare();assertTrue(model.capture());model.captured("OWN",photo());until(()->model.state.getValue()==StudentQrModel.Phase.UNCERTAIN);
        String originalEvent=model.exchange().client_event_id;model.retry();until(()->model.state.getValue()!=StudentQrModel.Phase.UPLOADING);
        assertEquals(StudentQrModel.Phase.SUCCESS,model.state.getValue());assertEquals(originalEvent,model.receipt().client_event_id);assertEquals(2,uploads);assertEquals(3,posts);
        String one=new String(uploadBodies.get(0),java.nio.charset.StandardCharsets.ISO_8859_1),two=new String(uploadBodies.get(1),java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(one.contains(originalEvent));assertTrue(two.contains(originalEvent));
        assertEquals(one.substring(one.indexOf("Content-Type: image/jpeg"),one.lastIndexOf("\r\n--")),two.substring(two.indexOf("Content-Type: image/jpeg"),two.lastIndexOf("\r\n--")));
    }
    @Test public void wrongReceiptNeverBecomesSuccess()throws Exception{
        wrongReceipt=true;prepare();assertTrue(model.capture());model.captured("OWN",photo());until(()->model.state.getValue()!=StudentQrModel.Phase.UPLOADING);
        assertEquals(StudentQrModel.Phase.UNCERTAIN,model.state.getValue());assertNull(model.receipt());
    }
    @Test public void logoutAndExpiryPreventCaptureOrUpload()throws Exception{
        prepare();org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(121));assertTrue(model.expire());assertFalse(model.capture());assertEquals(0,uploads);
        StudentSession.clear();model.sessionChanged();assertEquals(StudentQrModel.Phase.ENDED,model.state.getValue());
    }
    @Test public void wrongStudentOrNonOwnedPhotoIsRejectedWithoutDeletingOtherFiles()throws Exception{
        prepare();assertTrue(model.capture());File outside=new File(app.getFilesDir(),"temp_avatar_unrelated.jpg");try(FileOutputStream out=new FileOutputStream(outside)){out.write(new byte[]{1,2,3,4});}
        model.captured("OWN",outside.getPath());assertEquals(StudentQrModel.Phase.ERROR,model.state.getValue());assertTrue(outside.exists());assertEquals(0,uploads);
    }
    @Test public void anonymousAndCraftedFaceEntriesAreDenied(){
        var intent=new Intent(app,FaceCaptureActivity.class).putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,"OTHER")
                .putExtra(FaceCaptureActivity.EXTRA_MODE,FaceCaptureActivity.MODE_CHECKIN).putExtra(FaceCaptureActivity.EXTRA_PHOTO_ONLY,true);
        try(var c=Robolectric.buildActivity(FaceCaptureActivity.class,intent)){
            Shadows.shadowOf(c.get()).setCallingActivity(new ComponentName(app,StudentQrActivity.class));c.create();assertTrue(c.get().isFinishing());
        }
        StudentSession.clear();try(var c=Robolectric.buildActivity(StudentQrActivity.class).create()){assertTrue(c.get().isFinishing());}
        try(var c=Robolectric.buildActivity(QrScannerActivity.class).create()){assertTrue(c.get().isFinishing());}
    }
    @Test public void teacherStagedPhotoCannotBeUploadedAsStudentEvidence()throws Exception{
        Bitmap image=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);String path;
        try{path=FacePhotoFiles.stage(app,"students",image);}finally{image.recycle();}
        try{assertThrows(IOException.class,()->QrPhotoEvidence.read(app,path));QrPhotoEvidence.delete(app,path);assertTrue(new File(path).exists());}
        finally{FacePhotoFiles.deleteTemp(path);}
    }
    @Test public void logoutCannotReturnAStudentCaptureEvenWithCompletedLocalGate()throws Exception{
        FaceCaptureActivity activity=Robolectric.buildActivity(FaceCaptureActivity.class).get();
        var student=FaceCaptureActivity.class.getDeclaredField("qrStudentSession");student.setAccessible(true);student.set(activity,StudentSession.current(app));
        var g=FaceCaptureActivity.class.getDeclaredField("recognitionGate");g.setAccessible(true);var gate=(FaceCaptureLivenessGate)g.get(activity);gate.resume();gate.complete();
        StudentSession.clear();Bitmap image=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        try{var save=FaceCaptureActivity.class.getDeclaredMethod("savePhotoAndReturn",Bitmap.class,float[].class,float[].class,long.class);save.setAccessible(true);
            save.invoke(activity,image,null,null,gate.session());assertFalse(activity.isFinishing());assertEquals(0,Shadows.shadowOf(activity).getResultCode());
        }finally{image.recycle();}
    }
    @Test public void missingPolicyNeverOpensCaptureAndGpsCannotBorrowTeacherOffSettings()throws Exception{
        missingPolicy=true;prepare();assertEquals(StudentQrModel.Phase.ERROR,model.state.getValue());assertFalse(model.capture());assertEquals(0,uploads);
        missingPolicy=false;gpsRequired=true;prepare();assertEquals(StudentQrModel.Phase.CAPTURE,model.state.getValue());
        assertFalse(model.capture());assertFalse(model.contextMessage().isEmpty());assertEquals(0,uploads);
    }
    @After public void cleanup(){model.onCleared();client.dispatcher().cancelAll();StudentSession.clear();AccessPolicy.clearSession(app);FaceDatabase.closeInstance();DatabaseHelper.resetInstance();app.deleteDatabase("attendance.db");}
}
