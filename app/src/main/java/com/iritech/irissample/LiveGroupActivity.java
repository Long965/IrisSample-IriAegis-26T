package com.iritech.irissample;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.Camera;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import com.iritech.irissample.face.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in supervised Local live mode: passive + blink + stable identity, never static-photo bypass. */
@SuppressWarnings("deprecation")
public class LiveGroupActivity extends AppCompatActivity implements SurfaceHolder.Callback {
    private GroupFaceRepository repository;private String subject;
    private SurfaceView surface;private GroupFaceOverlayView overlay;private Camera camera;private Button confirm;private TextView status;
    private volatile boolean active,processing,committing;private volatile int epoch,lifecycleEpoch;
    private int rotation,width,height;private long sampled,uiFrameTime;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LiveGroupGate gate=new LiveGroupGate(.65f,.35f);
    private final LiveGroupFaceTracker identities=new LiveGroupFaceTracker();
    private FaceDetector detector;private Mbf512EmbeddingHelper model;private AntiSpoofHelper spoof;
    private volatile boolean modelsReady;
    private android.speech.tts.TextToSpeech speech;private boolean speechReady;
    private AttendanceContextGuard.Monitor contextMonitor;
    private List<String> ready=Collections.emptyList();
    private LinearLayout individualRows,readyRows;private String verifying,pendingIndividual;
    private long individualReturnedAt;
    private List<LiveGroupReadyList.Entry> readyEntries=Collections.emptyList();
    private final Set<String> dismissed=new HashSet<>();
    private final Runnable expiry=new Runnable(){public void run(){if(!active)return;
        if(SystemClock.elapsedRealtime()-uiFrameTime>LiveGroupGate.FRESH_MS){if(overlay!=null)overlay.clear();if(individualRows!=null)individualRows.removeAllViews();}
        renderReady();
        main.postDelayed(this,250);
    }};
    static Intent intent(Context c,String subject){return new Intent(c,LiveGroupActivity.class).putExtra("subject_id",subject).putExtra("identity",ExistingStudentEnrollmentRepository.identity(c));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        subject=getIntent().getStringExtra("subject_id");Bundle identity=getIntent().getBundleExtra("identity");
        if(identity==null){finish();return;}repository=new GroupFaceRepository(this,subject,identity);
        if(!repository.authorized()){finish();return;}
        LinearLayout content=FeatureUi.screen(this,getString(R.string.live_group_title));
        FeatureUi.text(content,getString(R.string.live_group_notice));
        FrameLayout frame=new FrameLayout(this);surface=new SurfaceView(this);surface.getHolder().addCallback(this);overlay=new GroupFaceOverlayView(this);
        frame.addView(surface,new FrameLayout.LayoutParams(-1,-1));frame.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        content.addView(frame,new LinearLayout.LayoutParams(-1,FeatureUi.dp(this,360)));
        status=FeatureUi.text(content,getString(R.string.live_group_wait));FeatureUi.status(status);
        FeatureUi.text(content,getString(R.string.live_group_ready_title));
        readyRows=new LinearLayout(this);readyRows.setOrientation(LinearLayout.VERTICAL);content.addView(readyRows);
        confirm=FeatureUi.button(content,getString(R.string.live_group_confirm_count,0));confirm.setEnabled(false);confirm.setOnClickListener(v->review());
        FeatureUi.button(content,getString(R.string.live_group_reset)).setOnClickListener(v->{if(!committing)reset();});
        individualRows=new LinearLayout(this);individualRows.setOrientation(LinearLayout.VERTICAL);content.addView(individualRows);
        worker.execute(()->{try{loadModels();modelsReady=true;}catch(Exception error){main.post(()->{if(!isFinishing())status.setText(R.string.live_group_error);});}});
        speech=new android.speech.tts.TextToSpeech(this,code->{if(code==android.speech.tts.TextToSpeech.SUCCESS&&speech!=null)
            speechReady=speech.setLanguage(new Locale("vi","VN"))>=0;});
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},94);
    }
    private boolean allowed(){return active&&!isFinishing()&&repository!=null&&repository.authorized();}
    private void reset(){epoch++;ready=Collections.emptyList();readyEntries=Collections.emptyList();dismissed.clear();if(confirm!=null)confirm.setEnabled(false);if(readyRows!=null)readyRows.removeAllViews();if(overlay!=null)overlay.clear();if(individualRows!=null)individualRows.removeAllViews();if(!worker.isShutdown())worker.execute(()->{gate.clear();identities.clear();identities.ready.clear();});}
    private void renderReady(){
        if(readyRows==null)return;long now=SystemClock.elapsedRealtime();readyRows.removeAllViews();List<String> ids=new ArrayList<>();
        for(LiveGroupReadyList.Entry e:readyEntries)if(!dismissed.contains(e.id)&&now>=e.passed&&now-e.passed<=LiveGroupReadyList.RETAIN_MS){
            ids.add(e.id);long seconds=(LiveGroupReadyList.RETAIN_MS-(now-e.passed)+999)/1000;
            FeatureUi.text(readyRows,getString(e.visible(now)?R.string.live_group_ready_visible:R.string.live_group_ready_left,e.name,seconds));
            FeatureUi.button(readyRows,getString(R.string.live_group_remove,e.name)).setOnClickListener(v->{
                if(!allowed()||committing)return;dismissed.add(e.id);int request=epoch;
                worker.execute(()->{if(request==epoch)identities.ready.remove(e.id);});renderReady();});
        }
        ready=ids;confirm.setText(getString(R.string.live_group_confirm_count,ready.size()));
        confirm.setEnabled(allowed()&&!committing&&ready.size()>=2&&ready.size()<=5);
    }
    private void review(){
        renderReady();if(!allowed()||committing||ready.size()<2)return;
        List<String> expected=new ArrayList<>(ready);int request=epoch;StringBuilder names=new StringBuilder();
        for(LiveGroupReadyList.Entry e:readyEntries)if(expected.contains(e.id))names.append(e.name).append(" (").append(e.id).append(")\n");
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.live_group_review_title)
                .setMessage(getString(R.string.live_group_review_notice)+"\n\n"+names)
                .setPositiveButton(android.R.string.ok,(d,w)->{if(request==epoch)commit(expected);}).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void loadModels() throws Exception {
        if(detector==null)detector=FaceDetection.getClient(new FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL).enableTracking().build());
        if(model==null)model=new Mbf512EmbeddingHelper(getApplicationContext());
        if(spoof==null)spoof=new AntiSpoofHelper(getApplicationContext());
        if(!spoof.isModelLoaded())throw new IllegalStateException();
    }
    private void open(){
        if(!allowed()||camera!=null||surface==null||!surface.getHolder().getSurface().isValid()||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();int index=-1;
            for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK){index=i;break;}}
            if(index<0)throw new IllegalStateException();Camera.getCameraInfo(index,info);
            rotation=(info.orientation-getWindowManager().getDefaultDisplay().getRotation()*90+360)%360;
            camera=Camera.open(index);Camera.Parameters p=camera.getParameters();Camera.Size chosen=null;
            for(Camera.Size size:p.getSupportedPreviewSizes())if(size.width>=640&&size.height>=480&&(long)size.width*size.height<=1280*720
                    &&(chosen==null||size.width*size.height>chosen.width*chosen.height))chosen=size;
            if(chosen==null)throw new IllegalStateException();width=chosen.width;height=chosen.height;
            p.setPreviewSize(width,height);p.setPreviewFormat(ImageFormat.NV21);
            if(p.getSupportedFocusModes()!=null&&p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
            camera.setParameters(p);camera.setDisplayOrientation(rotation);camera.setPreviewDisplay(surface.getHolder());
            camera.setPreviewCallback((bytes,source)->{
                long now=SystemClock.elapsedRealtime();
                if(!allowed()||!modelsReady||processing||committing||now-sampled<180)return;
                sampled=now;processing=true;int request=epoch;int w=width,h=height,r=rotation;byte[] copy=bytes.clone();
                worker.execute(()->analyze(copy,w,h,r,request,now));
            });camera.startPreview();
        }catch(Exception error){release();status.setText(R.string.live_group_error);}
    }
    private void analyze(byte[] bytes,int width,int height,int rotation,int request,long captured){
        Bitmap raw=null,upright=null;
        try{
            if(!active||request!=epoch)return;
            if(AttendanceContextGuard.check(this,subject)!=AttendanceContextPolicy.Verdict.PASS)throw new SecurityException();
            if(!modelsReady)throw new IllegalStateException();
            ByteArrayOutputStream jpeg=new ByteArrayOutputStream();
            if(!new YuvImage(bytes,ImageFormat.NV21,width,height,null).compressToJpeg(new Rect(0,0,width,height),90,jpeg))throw new IllegalStateException();
            byte[] encoded=jpeg.toByteArray();try{raw=BitmapFactory.decodeByteArray(encoded,0,encoded.length);}finally{Arrays.fill(encoded,(byte)0);}
            if(raw==null)throw new IllegalStateException();Matrix matrix=new Matrix();matrix.postRotate(rotation);
            upright=Bitmap.createBitmap(raw,0,0,raw.getWidth(),raw.getHeight(),matrix,true);
            // Keep this bitmap alive until ML Kit completes. Single in-flight worker drops incoming
            // frames; leaving the screen stops camera immediately and invalidates pending evidence.
            List<Face> faces=Tasks.await(detector.process(InputImage.fromBitmap(upright,0)));
            if(faces==null||faces.size()>5)throw new IllegalArgumentException();
            List<Integer> trackIds=new ArrayList<>();for(Face f:faces)trackIds.add(f.getTrackingId()==null?-1:f.getTrackingId());
            identities.begin(trackIds,captured);
            List<GroupFaceMatcher.Match> matches=new ArrayList<>();List<Boolean> real=new ArrayList<>(),quality=new ArrayList<>();
            // Read the current roster once if inference is needed; never retain biometric vectors in the tracker.
            List<com.iritech.irissample.database.face.Mbf512Candidate> roster=null;
            for(int id:trackIds)if(!identities.locked(id)){roster=repository.candidates();break;}
            final var candidates=roster;
            final Bitmap image=upright;
            for(Face face:faces){
                Rect b=face.getBoundingBox();boolean live=false;
                boolean usable=b.width()>=100&&b.height()>=100&&Math.abs(face.getHeadEulerAngleY())<18&&Math.abs(face.getHeadEulerAngleZ())<18;
                quality.add(usable);
                if(usable){
                    int half=(int)(Math.max(b.width(),b.height())*2.7f/2);int x=Math.max(0,b.centerX()-half),y=Math.max(0,b.centerY()-half);
                    int cw=Math.min(upright.getWidth()-x,half*2),ch=Math.min(upright.getHeight()-y,half*2);
                    if(cw>0&&ch>0){Bitmap crop=Bitmap.createBitmap(upright,x,y,cw,ch);if(crop==upright)crop=upright.copy(Bitmap.Config.ARGB_8888,false);try{live=spoof.classifyFace(crop).isReal();}finally{crop.recycle();}}
                }
                int id=face.getTrackingId()==null?-1:face.getTrackingId();
                final boolean passive=live;
                matches.add(identities.identify(id,b.exactCenterX(),b.exactCenterY(),Math.max(b.width(),b.height()),passive,captured,()->{
                    var landmarks=FaceAlignmentHelper.extractLandmarks(face);
                    if(landmarks==null)return new GroupFaceMatcher.Match(null,null,false);
                    Bitmap aligned=FaceAlignmentHelper.align(image,landmarks);float[] vector=null;
                    try{vector=model.getFaceEmbedding(aligned);
                        // A cache can expire during identify; reload only in that case.
                        return GroupFaceMatcher.match(Collections.singletonList(vector),candidates==null?repository.candidates():candidates).get(0);
                    }finally{if(vector!=null)Arrays.fill(vector,0);aligned.recycle();}
                }));real.add(live);
            }
            if(!identities.unique(matches))throw new SecurityException();
            List<LiveGroupGate.Observation> evidence=new ArrayList<>();
            for(int i=0;i<faces.size();i++){Face f=faces.get(i);Rect b=f.getBoundingBox();
                evidence.add(new LiveGroupGate.Observation(f.getTrackingId()==null?-1:f.getTrackingId(),matches.get(i).studentId,real.get(i),
                        f.getLeftEyeOpenProbability(),f.getRightEyeOpenProbability(),b.exactCenterX(),b.exactCenterY(),Math.max(b.width(),b.height())));}
            gate.frame(evidence,captured);long now=SystemClock.elapsedRealtime();
            identities.ready.snapshot(now);
            for(int i=0;i<matches.size();i++){GroupFaceMatcher.Match m=matches.get(i);
                identities.ready.observe(m.studentId,m.name,gate.green(evidence.get(i).track,now)&&identities.locked(evidence.get(i).track),captured);}
            List<LiveGroupReadyList.Entry> approved=identities.ready.snapshot(now);
            List<Rect> boxes=new ArrayList<>();List<String> labels=new ArrayList<>();List<Integer> colors=new ArrayList<>();
            for(int i=0;i<faces.size();i++){
                boxes.add(new Rect(faces.get(i).getBoundingBox()));
                LiveGroupFaceTracker.State state=identities.state(evidence.get(i).track,quality.get(i),real.get(i),gate,now);
                colors.add(state==LiveGroupFaceTracker.State.SPOOF?Color.RED:state==LiveGroupFaceTracker.State.READY?Color.GREEN:state==LiveGroupFaceTracker.State.BLINK?Color.YELLOW:Color.LTGRAY);
                labels.add(state==LiveGroupFaceTracker.State.SPOOF?getString(R.string.live_group_suspect):state==LiveGroupFaceTracker.State.READY?matches.get(i).name+" • "+getString(R.string.live_group_passed)
                        :state==LiveGroupFaceTracker.State.BLINK?matches.get(i).name+" • "+getString(R.string.live_group_blink):getString(R.string.live_group_identifying));
            }
            int iw=upright.getWidth(),ih=upright.getHeight();
            main.post(()->{if(!allowed()||request!=epoch)return;uiFrameTime=captured;readyEntries=approved;renderReady();overlay.show(boxes,labels,colors,iw,ih,false);status.setText(R.string.live_group_wait_retained);
                individualRows.removeAllViews();
                for(int i=0;i<matches.size();i++)if(colors.get(i)==Color.YELLOW){GroupFaceMatcher.Match m=matches.get(i);
                    FeatureUi.button(individualRows,getString(R.string.live_group_individual,m.name)).setOnClickListener(v->{if(request==epoch)verify(m.studentId);});}
            });
        }catch(Exception error){gate.clear();identities.clear();main.post(()->{if(request==epoch&&active){readyEntries=Collections.emptyList();renderReady();individualRows.removeAllViews();overlay.clear();status.setText(R.string.live_group_error);}});}
        finally{Arrays.fill(bytes,(byte)0);if(upright!=null&&upright!=raw)upright.recycle();if(raw!=null)raw.recycle();processing=false;}
    }
    private void verify(String id){
        if(!allowed()||committing||verifying!=null||!repository.enrolled(id)||!AttendanceContextGuard.require(this,subject))return;
        verifying=id;release();
        startActivityForResult(new Intent(this,FaceCaptureActivity.class)
                .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,id).putExtra(FaceCaptureActivity.EXTRA_MODE,FaceCaptureActivity.MODE_CHECKIN)
                .putExtra(FaceCaptureActivity.EXTRA_FOLDER,FaceCaptureActivity.FOLDER_STUDENTS).putExtra("subject_id",subject),95);
    }
    static boolean validIndividualResult(String expected,int result,Intent data){
        return expected!=null&&result==RESULT_OK&&data!=null&&data.getBooleanExtra(FaceCaptureActivity.RESULT_FACE_MATCHED,false)
                &&expected.equals(data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID))&&data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH)==null;
    }
    @Override protected void onActivityResult(int code,int result,Intent data){super.onActivityResult(code,result,data);if(code!=95)return;
        String expected=verifying;verifying=null;
        if(validIndividualResult(expected,result,data)&&repository!=null&&repository.authorized()){pendingIndividual=expected;individualReturnedAt=SystemClock.elapsedRealtime();}
        else if(status!=null)status.setText(R.string.live_group_retry);
    }
    private void saveIndividual(){
        String id=pendingIndividual;pendingIndividual=null;if(id==null||!allowed())return;
        committing=true;int request=lifecycleEpoch;long returned=individualReturnedAt;
        worker.execute(()->{boolean saved=false;
            try{saved=LiveGroupRecorder.record(this,repository,Collections.singletonList(id),()->active&&request==lifecycleEpoch
                    &&SystemClock.elapsedRealtime()>=returned&&SystemClock.elapsedRealtime()-returned<=LiveGroupReadyList.RETAIN_MS
                    &&AttendanceContextGuard.check(this,subject)==AttendanceContextPolicy.Verdict.PASS);}catch(RuntimeException ignored){}
            boolean done=saved;main.post(()->{committing=false;if(!allowed()||request!=lifecycleEpoch)return;
                status.setText(done?getString(R.string.live_group_spoken,1):getString(R.string.live_group_retry));
                if(done&&speechReady&&speech!=null)speech.speak(getString(R.string.live_group_spoken,1),android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"individual-saved");});
        });
    }
    private void commit(List<String> expected){
        renderReady();
        if(!allowed()||committing)return;
        if(expected.size()<2||!expected.equals(ready)){status.setText(R.string.live_group_retry);return;}
        if(!AttendanceContextGuard.require(this,subject))return;
        committing=true;confirm.setEnabled(false);int request=epoch;
        worker.execute(()->{
            boolean saved=false;
            try{
                if(request==epoch&&active&&expected.equals(identities.ready.ids(SystemClock.elapsedRealtime())))saved=LiveGroupRecorder.record(this,repository,expected,
                        ()->active&&request==epoch&&expected.equals(identities.ready.ids(SystemClock.elapsedRealtime()))&&AttendanceContextGuard.check(this,subject)==AttendanceContextPolicy.Verdict.PASS);
            }catch(RuntimeException ignored){}finally{gate.clear();identities.clear();}
            boolean done=saved;main.post(()->{committing=false;if(request!=epoch||!active)return;reset();status.setText(done?R.string.live_group_saved:R.string.live_group_retry);
                if(done&&speechReady&&speech!=null)speech.speak(getString(R.string.live_group_spoken,expected.size()),android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"group-saved");});
        });
    }
    private void release(){if(camera!=null){Camera old=camera;camera=null;try{old.setPreviewCallback(null);old.stopPreview();}catch(RuntimeException ignored){}try{old.release();}catch(RuntimeException ignored){}}}
    @Override protected void onResume(){super.onResume();active=true;if(repository==null)return;if(!allowed()){finish();return;}contextMonitor=new AttendanceContextGuard.Monitor(this,subject);main.post(expiry);saveIndividual();open();}
    @Override protected void onPause(){active=false;lifecycleEpoch++;main.removeCallbacks(expiry);reset();release();if(speech!=null)speech.stop();if(contextMonitor!=null){contextMonitor.close();contextMonitor=null;}super.onPause();}
    @Override protected void onDestroy(){active=false;epoch++;main.removeCallbacksAndMessages(null);release();worker.execute(()->{
        gate.clear();identities.clear();try{if(detector!=null)detector.close();}catch(Exception ignored){}
        try{if(model!=null)model.close();}catch(Exception ignored){}try{if(spoof!=null)spoof.close();}catch(Exception ignored){}
    });worker.shutdown();if(speech!=null){speech.shutdown();speech=null;}super.onDestroy();}
    @Override public void surfaceCreated(SurfaceHolder holder){open();}
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int height){release();reset();open();}
    @Override public void surfaceDestroyed(SurfaceHolder holder){release();reset();}
    @Override public void onRequestPermissionsResult(int c,String[] p,int[] r){super.onRequestPermissionsResult(c,p,r);if(c==94&&r.length>0&&r[0]==PackageManager.PERMISSION_GRANTED)open();}
}
