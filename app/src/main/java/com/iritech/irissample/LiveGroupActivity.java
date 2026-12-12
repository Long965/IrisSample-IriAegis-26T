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
    private int rotation,width,height;private volatile boolean frontCamera;private long sampled,uiFrameTime;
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
    private static final long INDIVIDUAL_RESULT_MS=15000, SLOW_FRAME_MS=700;
    private static final int FULL_PIXELS=1920*1080, LIGHT_PIXELS=1280*720;
    private volatile boolean light;private int slowFrames;private String shownList;
    /** Automatic mode: stricter identity rules, then a cancellable wait before saving. */
    static final long AUTO_WAIT_MS=3000;private static final int CAMERA_DP=360,AUTO_CAMERA_DP=320;static final double AUTO_MARGIN=.05;
    private static final int AUTO_FRAMES=5;
    /** Automatic strictness: normal, strict, exam. Provisional values, not measured on a real class. */
    private static final double[] LEVEL_MARGIN={AUTO_MARGIN,.08,.12};
    private static final int[] LEVEL_FRAMES={AUTO_FRAMES,7,9};
    private volatile int level;private Spinner levelPicker;
    private volatile boolean voiceOn=true;private TextView progress;private long progressAt;
    private double autoMargin(){return LEVEL_MARGIN[Math.max(0,Math.min(level,LEVEL_MARGIN.length-1))];}
    private int autoFrames(){return LEVEL_FRAMES[Math.max(0,Math.min(level,LEVEL_FRAMES.length-1))];}
    private volatile boolean autoMode;private Switch auto;private TextView notice,readyTitle;private View cameraFrame;private long holdStatus;
    private final Map<String,Long> countdown=new HashMap<>();
    private final Map<String,TextView> timers=new HashMap<>();
    private final LiveGroupAnnouncer announcer=new LiveGroupAnnouncer();
    private final Set<String> recorded=Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>());
    private List<LiveGroupReadyList.Entry> readyEntries=Collections.emptyList();
    private final Set<String> dismissed=new HashSet<>();
    private final Runnable expiry=new Runnable(){public void run(){if(!active)return;
        if(SystemClock.elapsedRealtime()-uiFrameTime>LiveGroupGate.FRESH_MS){if(overlay!=null)overlay.clear();if(individualRows!=null)individualRows.removeAllViews();}
        renderReady();refreshProgress();
        main.postDelayed(this,250);
    }};
    static Intent intent(Context c,String subject){return new Intent(c,LiveGroupActivity.class).putExtra("subject_id",subject).putExtra("identity",ExistingStudentEnrollmentRepository.identity(c));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        subject=getIntent().getStringExtra("subject_id");Bundle identity=getIntent().getBundleExtra("identity");
        if(identity==null){finish();return;}repository=new GroupFaceRepository(this,subject,identity);
        if(!repository.authorized()){finish();return;}
        LinearLayout content=FeatureUi.screen(this,getString(R.string.live_group_title));
        notice=FeatureUi.explain(FeatureUi.text(content,getString(R.string.live_group_notice)));slim(notice,0,4);
        auto=new Switch(this);auto.setText(R.string.live_group_auto);content.addView(auto);
        auto.setOnCheckedChangeListener((v,enabled)->{
            if(!enabled){setAuto(false);return;}
            new androidx.appcompat.app.AlertDialog.Builder(this).setMessage(R.string.live_group_auto_notice)
                    .setPositiveButton(android.R.string.ok,(d,w)->setAuto(true))
                    .setNegativeButton(android.R.string.cancel,(d,w)->auto.setChecked(false))
                    .setOnCancelListener(d->auto.setChecked(false)).show();
        });
        levelPicker=new Spinner(this);levelPicker.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
                new String[]{getString(R.string.live_group_level_normal),getString(R.string.live_group_level_strict),getString(R.string.live_group_level_exam)}));
        levelPicker.setVisibility(View.GONE);content.addView(levelPicker);
        levelPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id){if(position!=level){level=position;reset();}}
            @Override public void onNothingSelected(AdapterView<?> parent){}});
        CheckBox voice=new CheckBox(this);voice.setText(R.string.live_group_voice);voice.setChecked(true);content.addView(voice);
        voice.setOnCheckedChangeListener((v,on)->{voiceOn=on;if(!on&&speech!=null)speech.stop();});
        FrameLayout frame=new FrameLayout(this);surface=new SurfaceView(this);surface.getHolder().addCallback(this);overlay=new GroupFaceOverlayView(this);
        frame.addView(surface,new FrameLayout.LayoutParams(-1,-1));frame.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        content.addView(frame,new LinearLayout.LayoutParams(-1,FeatureUi.dp(this,CAMERA_DP)));cameraFrame=frame;
        FeatureUi.button(content,getString(R.string.camera_switch)).setOnClickListener(v->{
            if(!allowed()||committing||verifying!=null)return;
            frontCamera=!frontCamera;release();restartTracking();open();
        });
        status=FeatureUi.text(content,getString(R.string.live_group_wait));FeatureUi.status(status);slim(status,10,8);
        progress=FeatureUi.text(content,"");slim(progress,0,4);progress.setVisibility(View.GONE);
        readyTitle=FeatureUi.text(content,getString(R.string.live_group_tap_manual));slim(readyTitle,0,6);readyTitle.setVisibility(View.GONE);
        readyRows=new LinearLayout(this);readyRows.setOrientation(LinearLayout.VERTICAL);content.addView(readyRows);
        confirm=FeatureUi.button(content,getString(R.string.live_group_confirm_count,0));confirm.setEnabled(false);confirm.setOnClickListener(v->review());
        FeatureUi.button(content,getString(R.string.live_group_reset)).setOnClickListener(v->{if(!committing)reset();});
        individualRows=new LinearLayout(this);individualRows.setOrientation(LinearLayout.VERTICAL);content.addView(individualRows);
        worker.execute(()->{try{loadModels();modelsReady=true;}catch(Exception error){main.post(()->{if(!isFinishing())status.setText(R.string.live_group_error);});}});
        speech=new android.speech.tts.TextToSpeech(this,code->{if(code==android.speech.tts.TextToSpeech.SUCCESS&&speech!=null)
            speechReady=speech.setLanguage(new Locale("vi","VN"))>=0;});
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},94);
    }
    /** Compact text: no card around plain lines, so the list stays on screen below the camera. */
    private void slim(TextView view,int padding,int bottom){
        if(padding==0)view.setBackground(null);int p=FeatureUi.dp(this,padding);view.setPadding(p,p,p,p);
        ((LinearLayout.LayoutParams)view.getLayoutParams()).bottomMargin=FeatureUi.dp(this,bottom);
    }
    /** One tappable line per student: name on the left, countdown or state on the right. */
    private TextView readyRow(String id,String name,String state){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);FeatureUi.card(row);
        row.setPadding(FeatureUi.dp(this,12),FeatureUi.dp(this,8),FeatureUi.dp(this,12),FeatureUi.dp(this,8));
        row.setMinimumHeight(FeatureUi.dp(this,40));((LinearLayout.LayoutParams)row.getLayoutParams()).bottomMargin=FeatureUi.dp(this,4);
        TextView who=new TextView(this),what=new TextView(this);FeatureUi.body(who);FeatureUi.body(what);who.setText(name);what.setText(state);
        who.setMaxLines(1);who.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(who,new LinearLayout.LayoutParams(0,-2,1));row.addView(what,new LinearLayout.LayoutParams(-2,-2));
        row.setContentDescription(getString(R.string.live_group_remove,name));
        row.setOnClickListener(v->{
            if(!allowed()||committing)return;forget(id);
            if(autoMode)announcer.ignore(id);
            String message=getString(R.string.live_group_cancelled,name);notice(message);if(autoMode)say(message);
        });
        readyRows.addView(row);return what;
    }
    private boolean allowed(){return active&&!isFinishing()&&repository!=null&&repository.authorized();}
    private void reset(){epoch++;countdown.clear();recorded.clear();announcer.clear();final int frames=autoMode?autoFrames():3;ready=Collections.emptyList();readyEntries=Collections.emptyList();dismissed.clear();if(confirm!=null)confirm.setEnabled(false);if(readyRows!=null)readyRows.removeAllViews();shownList=null;if(readyTitle!=null)readyTitle.setVisibility(View.GONE);if(overlay!=null)overlay.clear();if(individualRows!=null)individualRows.removeAllViews();if(!worker.isShutdown())worker.execute(()->{gate.clear();identities.clear();identities.ready.clear();identities.required=frames;});}
    /** Camera interruption: discard in-progress evidence but keep students who already passed. */
    private void restartTracking(){epoch++;countdown.clear();if(overlay!=null)overlay.clear();if(individualRows!=null)individualRows.removeAllViews();if(!worker.isShutdown())worker.execute(()->{gate.clear();identities.dropTracks();});}
    private void setAuto(boolean enabled){
        if(autoMode==enabled)return;autoMode=enabled;reset();
        confirm.setVisibility(enabled?View.GONE:View.VISIBLE);levelPicker.setVisibility(enabled?View.VISIBLE:View.GONE);
        notice.setText(enabled?R.string.live_group_auto_short:R.string.live_group_notice);
        cameraFrame.getLayoutParams().height=FeatureUi.dp(this,enabled?AUTO_CAMERA_DP:CAMERA_DP);cameraFrame.requestLayout();
    }
    private void renderReady(){
        if(readyRows==null)return;long now=SystemClock.elapsedRealtime();List<String> ids=new ArrayList<>();
        List<LiveGroupReadyList.Entry> shown=new ArrayList<>();StringBuilder signature=new StringBuilder();
        for(LiveGroupReadyList.Entry e:readyEntries)if(!dismissed.contains(e.id)){
            ids.add(e.id);shown.add(e);signature.append(e.id).append(e.visible(now)?'+':'-').append('\n');
        }
        // Rebuild only on change, so a tap on a remove button is not lost to a redraw.
        if(!signature.toString().equals(shownList)){shownList=signature.toString();readyRows.removeAllViews();readyTitle.setVisibility(shown.isEmpty()?View.GONE:View.VISIBLE);
            readyTitle.setText(autoMode?R.string.live_group_tap_auto:R.string.live_group_tap_manual);
            timers.clear();
            for(LiveGroupReadyList.Entry e:shown)timers.put(e.id,readyRow(e.id,e.name,!e.visible(now)?getString(R.string.live_group_ready_left)
                    :autoMode?getString(R.string.live_group_auto_pending,AUTO_WAIT_MS/1000):getString(R.string.live_group_ready_visible)));
        }
        ready=ids;confirm.setText(getString(R.string.live_group_confirm_count,ready.size()));
        confirm.setEnabled(allowed()&&!committing&&ready.size()>=2&&ready.size()<=5);
        if(autoMode)countDown(shown,now);
    }
    /** A student must stay visible for the whole wait, so there is time to say "not me". */
    private void countDown(List<LiveGroupReadyList.Entry> shown,long now){
        countdown.keySet().retainAll(ready);
        if(!allowed()||committing)return;
        for(LiveGroupReadyList.Entry e:shown){
            if(!e.visible(now)){countdown.remove(e.id);continue;}
            Long since=countdown.get(e.id);
            if(since==null)countdown.put(e.id,now);
            else if(now-since>=AUTO_WAIT_MS){autoSave(e.id,e.name);return;}
            TextView timer=timers.get(e.id);
            if(timer!=null)timer.setText(getString(R.string.live_group_auto_pending,(AUTO_WAIT_MS-(since==null?0:now-since)+999)/1000));
        }
    }
    private void notice(String message){holdStatus=SystemClock.elapsedRealtime()+AUTO_WAIT_MS;status.setText(message);}
    /** "Đã ghi x/y": counted from saved attendance, refreshed at most every 3 seconds on the worker thread. */
    private void refreshProgress(){
        long now=SystemClock.elapsedRealtime();if(progress==null||now-progressAt<3000||worker.isShutdown())return;progressAt=now;
        worker.execute(()->{
            int total=0,done=0;
            try{for(String[] s:repository.students()){total++;if(repository.recordedToday(s[0]))done++;}}catch(RuntimeException ignored){return;}
            final int t=total,d=done;
            main.post(()->{if(!isFinishing()&&progress!=null){progress.setText(getString(R.string.live_group_progress,d,t));progress.setVisibility(t==0?View.GONE:View.VISIBLE);}});
        });
    }
    private void say(String message){
        if(voiceOn&&speechReady&&speech!=null)speech.speak(message,android.speech.tts.TextToSpeech.QUEUE_ADD,null,"auto");
    }
    private void speakResult(LiveGroupAnnouncer.Speech result){
        if(result==null)return;List<String> parts=new ArrayList<>();
        if(result.thanks)parts.add(getString(R.string.live_group_thanks));
        if(!result.failed.isEmpty())parts.add(getString(R.string.live_group_failed,android.text.TextUtils.join(", ",result.failed)));
        if(result.unknown)parts.add(getString(R.string.live_group_failed_unknown));
        String message=android.text.TextUtils.join(". ",parts);notice(message);say(message);
    }
    private void autoSave(String id,String name){
        countdown.remove(id);committing=true;int request=epoch;
        worker.execute(()->{
            boolean before=false,saved=false;
            try{
                before=repository.recordedToday(id);
                if(!before)saved=LiveGroupRecorder.record(this,repository,Collections.singletonList(id),
                        ()->active&&request==epoch&&identities.ready.ids(SystemClock.elapsedRealtime()).contains(id)
                                &&AttendanceContextGuard.check(this,subject)==AttendanceContextPolicy.Verdict.PASS);
            }catch(RuntimeException ignored){}
            boolean already=before,done=saved;
            main.post(()->{committing=false;if(!allowed()||request!=epoch)return;
                if(done||already){recorded.add(id);forget(id);}
                notice(done?getString(R.string.live_group_auto_saved,name):already?getString(R.string.live_group_auto_already,name)
                        :getString(R.string.live_group_retry));});
        });
    }
    private void forget(String id){
        dismissed.add(id);if(!worker.isShutdown())worker.execute(()->identities.ready.remove(id));renderReady();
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
        if(!allowed()||camera!=null||surface==null||surface.getHolder().getSurface()==null||!surface.getHolder().getSurface().isValid()||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();int index=-1;
            for(int pass=0;pass<2&&index<0;pass++){
                int wanted=frontCamera?Camera.CameraInfo.CAMERA_FACING_FRONT:Camera.CameraInfo.CAMERA_FACING_BACK;
                for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==wanted){index=i;break;}}
                if(index<0)frontCamera=!frontCamera; // no camera on that side: use the one the phone has
            }
            if(index<0)throw new IllegalStateException();Camera.getCameraInfo(index,info);
            int degrees=getWindowManager().getDefaultDisplay().getRotation()*90;
            rotation=frontCamera?(info.orientation+degrees)%360:(info.orientation-degrees+360)%360;
            camera=Camera.open(index);Camera.Parameters p=camera.getParameters();Camera.Size chosen=null;
            for(Camera.Size size:p.getSupportedPreviewSizes())if(size.width>=640&&size.height>=480&&(long)size.width*size.height<=(light?LIGHT_PIXELS:FULL_PIXELS)
                    &&(chosen==null||size.width*size.height>chosen.width*chosen.height))chosen=size;
            if(chosen==null)throw new IllegalStateException();width=chosen.width;height=chosen.height;
            p.setPreviewSize(width,height);p.setPreviewFormat(ImageFormat.NV21);
            if(p.getSupportedFocusModes()!=null&&p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
            camera.setParameters(p);camera.setDisplayOrientation(frontCamera?(360-rotation)%360:rotation);camera.setPreviewDisplay(surface.getHolder());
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
            if(faces==null)throw new IllegalStateException();
            if(faces.size()>5){gate.clear();identities.dropTracks();main.post(()->{if(request==epoch&&active){overlay.clear();individualRows.removeAllViews();status.setText(R.string.live_group_too_many);}});return;}
            List<Integer> trackIds=new ArrayList<>();for(Face f:faces)trackIds.add(f.getTrackingId()==null?-1:f.getTrackingId());
            identities.begin(trackIds,captured);
            List<GroupFaceMatcher.Match> matches=new ArrayList<>();List<Boolean> real=new ArrayList<>(),quality=new ArrayList<>();List<Integer> hints=new ArrayList<>();
            // Read the current roster once if inference is needed; never retain biometric vectors in the tracker.
            List<com.iritech.irissample.database.face.Mbf512Candidate> roster=null;
            for(int id:trackIds)if(!identities.locked(id)){roster=repository.candidates();break;}
            final var candidates=roster;
            final Bitmap image=upright;
            for(Face face:faces){
                Rect b=face.getBoundingBox();boolean live=false;
                int hint=FaceQualityHint.reason(b.width(),b.height(),face.getHeadEulerAngleY(),face.getHeadEulerAngleZ(),18,18);
                boolean usable=hint==0;
                quality.add(usable);hints.add(hint);
                if(usable){
                    int half=(int)(Math.max(b.width(),b.height())*2.7f/2);int x=Math.max(0,b.centerX()-half),y=Math.max(0,b.centerY()-half);
                    int cw=Math.min(upright.getWidth()-x,half*2),ch=Math.min(upright.getHeight()-y,half*2);
                    if(cw>0&&ch>0){Bitmap crop=Bitmap.createBitmap(upright,x,y,cw,ch);if(crop==upright)crop=upright.copy(Bitmap.Config.ARGB_8888,false);try{live=spoof.classifyFace(crop).isReal();}finally{crop.recycle();}}
                }
                int id=face.getTrackingId()==null?-1:face.getTrackingId();
                final boolean passive=live;
                // Poor framing is not a spoof verdict: do not revoke a student who already passed.
                if(!usable){identities.drop(id);matches.add(new GroupFaceMatcher.Match(null,null,false));real.add(false);continue;}
                matches.add(identities.identify(id,b.exactCenterX(),b.exactCenterY(),Math.max(b.width(),b.height()),passive,captured,()->{
                    var landmarks=FaceAlignmentHelper.extractLandmarks(face);
                    if(landmarks==null)return new GroupFaceMatcher.Match(null,null,false);
                    Bitmap aligned=FaceAlignmentHelper.align(image,landmarks);float[] vector=null;
                    try{vector=model.getFaceEmbedding(aligned);
                        // A cache can expire during identify; reload only in that case.
                        var found=GroupFaceMatcher.match(Collections.singletonList(vector),candidates==null?repository.candidates():candidates).get(0);
                        return autoMode&&found.studentId!=null&&found.margin<autoMargin()?new GroupFaceMatcher.Match(null,null,true):found;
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
                String known=matches.get(i).studentId;
                if(autoMode&&known!=null&&recorded.contains(known)){colors.add(Color.GREEN);labels.add(matches.get(i).name+" • "+getString(R.string.live_group_auto_done));continue;}
                colors.add(state==LiveGroupFaceTracker.State.SPOOF?Color.RED:state==LiveGroupFaceTracker.State.READY?Color.GREEN:state==LiveGroupFaceTracker.State.BLINK?Color.YELLOW:Color.LTGRAY);
                labels.add(state==LiveGroupFaceTracker.State.SPOOF?getString(R.string.live_group_suspect):state==LiveGroupFaceTracker.State.READY?matches.get(i).name+" • "+getString(R.string.live_group_passed)
                        :state==LiveGroupFaceTracker.State.BLINK?matches.get(i).name+" • "+getString(R.string.live_group_blink):hints.get(i)!=0?getString(hints.get(i))
                        :matches.get(i).ambiguous?getString(autoMode?R.string.live_group_auto_unsure:R.string.live_group_ambiguous)
                        :matches.get(i).studentId==null?getString(R.string.live_group_unmatched):getString(R.string.live_group_identifying));
            }
            int iw=upright.getWidth(),ih=upright.getHeight();
            // Only names that passed the consecutive-frame rule are ever spoken.
            Map<String,String> named=new LinkedHashMap<>();int unnamed=0;
            for(int i=0;i<matches.size();i++){GroupFaceMatcher.Match m=matches.get(i);
                if(m.studentId!=null&&(recorded.contains(m.studentId)||identities.locked(evidence.get(i).track)))named.put(m.studentId,m.name);
                else unnamed++;}
            final int strangers=unnamed;
            main.post(()->{if(!allowed()||request!=epoch)return;uiFrameTime=captured;readyEntries=approved;renderReady();overlay.show(boxes,labels,colors,iw,ih,frontCamera);
                if(autoMode)speakResult(announcer.frame(named,strangers,recorded,SystemClock.elapsedRealtime()));
                if(SystemClock.elapsedRealtime()>=holdStatus)status.setText(autoMode?R.string.live_group_auto_wait:R.string.live_group_wait_retained);
                individualRows.removeAllViews();
                for(int i=0;i<matches.size();i++)if(colors.get(i)==Color.YELLOW){GroupFaceMatcher.Match m=matches.get(i);
                    FeatureUi.button(individualRows,getString(R.string.live_group_individual,m.name)).setOnClickListener(v->{if(request==epoch)verify(m.studentId);});}
            });
        }catch(Exception error){
            // Context, authorization or duplicate-identity failures revoke the whole list.
            boolean revoke=error instanceof SecurityException;
            gate.clear();if(revoke)identities.clear();else identities.dropTracks();
            main.post(()->{if(request==epoch&&active){if(revoke)readyEntries=Collections.emptyList();renderReady();individualRows.removeAllViews();overlay.clear();status.setText(R.string.live_group_error);}});}
        finally{Arrays.fill(bytes,(byte)0);if(upright!=null&&upright!=raw)upright.recycle();if(raw!=null)raw.recycle();
            if(request==epoch)keepUp(width*height,SystemClock.elapsedRealtime()-captured);processing=false;}
    }
    /** Blink detection needs a steady frame rate, so a slow phone falls back to 720p. */
    private void keepUp(int pixels,long elapsed){
        slowFrames=elapsed>SLOW_FRAME_MS?slowFrames+1:0;
        if(!light&&pixels>LIGHT_PIXELS&&slowFrames>=3){light=true;main.post(()->{if(allowed()&&camera!=null){release();open();}});}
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
                    &&SystemClock.elapsedRealtime()>=returned&&SystemClock.elapsedRealtime()-returned<=INDIVIDUAL_RESULT_MS
                    &&AttendanceContextGuard.check(this,subject)==AttendanceContextPolicy.Verdict.PASS);}catch(RuntimeException ignored){}
            boolean done=saved;main.post(()->{committing=false;if(!allowed()||request!=lifecycleEpoch)return;
                if(done)forget(id);
                status.setText(done?getString(R.string.live_group_spoken,1):getString(R.string.live_group_retry));
                if(done&&voiceOn&&speechReady&&speech!=null)speech.speak(getString(R.string.live_group_spoken,1),android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"individual-saved");});
        });
    }
    private void commit(List<String> expected){
        renderReady();
        if(!allowed()||committing)return;
        if(expected.size()<2||!ready.containsAll(expected)){status.setText(R.string.live_group_retry);return;}
        if(!AttendanceContextGuard.require(this,subject))return;
        committing=true;confirm.setEnabled(false);int request=epoch;
        worker.execute(()->{
            boolean saved=false;
            try{
                if(request==epoch&&active&&identities.ready.ids(SystemClock.elapsedRealtime()).containsAll(expected))saved=LiveGroupRecorder.record(this,repository,expected,
                        ()->active&&request==epoch&&identities.ready.ids(SystemClock.elapsedRealtime()).containsAll(expected)&&AttendanceContextGuard.check(this,subject)==AttendanceContextPolicy.Verdict.PASS);
            }catch(RuntimeException ignored){}finally{gate.clear();identities.clear();}
            boolean done=saved;main.post(()->{committing=false;if(request!=epoch||!active)return;reset();status.setText(done?R.string.live_group_saved:R.string.live_group_retry);
                if(done&&voiceOn&&speechReady&&speech!=null)speech.speak(getString(R.string.live_group_spoken,expected.size()),android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"group-saved");});
        });
    }
    private void release(){if(camera!=null){Camera old=camera;camera=null;try{old.setPreviewCallback(null);old.stopPreview();}catch(RuntimeException ignored){}try{old.release();}catch(RuntimeException ignored){}}}
    @Override protected void onResume(){super.onResume();active=true;if(repository==null)return;if(!allowed()){finish();return;}contextMonitor=new AttendanceContextGuard.Monitor(this,subject);main.post(expiry);saveIndividual();open();}
    @Override protected void onPause(){active=false;lifecycleEpoch++;main.removeCallbacks(expiry);if(verifying!=null)restartTracking();else reset();release();if(speech!=null)speech.stop();if(contextMonitor!=null){contextMonitor.close();contextMonitor=null;}super.onPause();}
    @Override protected void onDestroy(){active=false;epoch++;main.removeCallbacksAndMessages(null);release();worker.execute(()->{
        gate.clear();identities.clear();try{if(detector!=null)detector.close();}catch(Exception ignored){}
        try{if(model!=null)model.close();}catch(Exception ignored){}try{if(spoof!=null)spoof.close();}catch(Exception ignored){}
    });worker.shutdown();if(speech!=null){speech.shutdown();speech=null;}super.onDestroy();}
    @Override public void surfaceCreated(SurfaceHolder holder){open();}
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int height){release();restartTracking();open();}
    @Override public void surfaceDestroyed(SurfaceHolder holder){release();restartTracking();}
    @Override public void onRequestPermissionsResult(int c,String[] p,int[] r){super.onRequestPermissionsResult(c,p,r);if(c==94&&r.length>0&&r[0]==PackageManager.PERMISSION_GRANTED)open();}
}
