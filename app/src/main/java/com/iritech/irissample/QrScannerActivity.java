package com.iritech.irissample;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Camera;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded, in-memory rear-camera QR reader. No gallery import or stored preview frames. */
@SuppressWarnings("deprecation")
public class QrScannerActivity extends AppCompatActivity implements SurfaceHolder.Callback,Camera.PreviewCallback {
    private StudentSession session;
    private SurfaceView preview;
    private TextView status;
    private Camera camera;
    private boolean foreground;
    private volatile int generation;
    private long lastDecode;
    private final AtomicBoolean decoding=new AtomicBoolean();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        session=StudentSession.current(this);
        android.content.ComponentName caller=getCallingActivity();
        if(session==null||caller==null||!StudentQrActivity.class.getName().equals(caller.getClassName())){finish();return;}
        LinearLayout body=FeatureUi.screen(this,getString(R.string.qr_scanner_title));
        FeatureUi.text(body,getString(R.string.qr_camera_hint));preview=new SurfaceView(this);
        body.addView(preview,new LinearLayout.LayoutParams(-1,FeatureUi.dp(this,360)));preview.getHolder().addCallback(this);
        status=FeatureUi.text(body,"");FeatureUi.button(body,getString(R.string.feature_back)).setOnClickListener(v->finish());
    }
    private boolean active(){return foreground&&!isFinishing()&&StudentSession.current(this)==session;}
    private void start(){
        if(!active()||camera!=null||preview==null||preview.getHolder().getSurface()==null||!preview.getHolder().getSurface().isValid())return;
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            ActivityCompat.requestPermissions(this,new String[]{Manifest.permission.CAMERA},1);return;
        }
        try{
            int chosen=-1;Camera.CameraInfo info=new Camera.CameraInfo();
            for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK){chosen=i;break;}}
            if(chosen<0)throw new IllegalStateException();camera=Camera.open(chosen);Camera.Parameters p=camera.getParameters();
            Camera.Size size=null;for(Camera.Size candidate:p.getSupportedPreviewSizes()){
                long area=(long)candidate.width*candidate.height;if(area<=1280*720&&(size==null||area>(long)size.width*size.height))size=candidate;
            }
            if(size==null)throw new IllegalStateException();p.setPreviewSize(size.width,size.height);p.setPreviewFormat(android.graphics.ImageFormat.NV21);
            List<String> focus=p.getSupportedFocusModes();if(focus!=null&&focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(p);Camera.getCameraInfo(chosen,info);
            int rotation=getWindowManager().getDefaultDisplay().getRotation();int degrees=rotation==Surface.ROTATION_90?90:rotation==Surface.ROTATION_180?180:rotation==Surface.ROTATION_270?270:0;
            camera.setDisplayOrientation((info.orientation-degrees+360)%360);camera.setPreviewDisplay(preview.getHolder());camera.setPreviewCallback(this);camera.startPreview();
        }catch(Exception error){release();status.setText(R.string.qr_camera_error);}
    }
    @Override public void onPreviewFrame(byte[] frame,Camera source){
        if(!active()||source!=camera||frame==null||SystemClock.elapsedRealtime()-lastDecode<400||!decoding.compareAndSet(false,true))return;
        int request=generation;Camera.Size size;
        try{size=source.getParameters().getPreviewSize();}catch(RuntimeException error){decoding.set(false);return;}
        int width=size.width,height=size.height;
        if(width<=0||height<=0||(long)width*height>1280*720||frame.length<width*height){decoding.set(false);return;}
        byte[] y=Arrays.copyOf(frame,width*height);lastDecode=SystemClock.elapsedRealtime();
        try{worker.execute(()->{
            String payload=null;
            try{
                Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));
                Result result=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new PlanarYUVLuminanceSource(y,width,height,0,0,width,height,false))),hints);
                DynamicQrProtocol.parse(result.getText());payload=result.getText();
            }catch(NotFoundException|IllegalArgumentException ignored){}
            finally{Arrays.fill(y,(byte)0);decoding.set(false);}
            String value=payload;if(value!=null)runOnUiThread(()->{
                if(request==generation&&active()){setResult(RESULT_OK,new Intent().putExtra("qr_payload",value));finish();}
            });
        });}catch(RejectedExecutionException error){Arrays.fill(y,(byte)0);decoding.set(false);}
    }
    private void release(){generation++;if(camera!=null){try{camera.setPreviewCallback(null);camera.stopPreview();}catch(RuntimeException ignored){}camera.release();camera=null;}}
    @Override protected void onResume(){super.onResume();foreground=true;if(session!=null&&StudentSession.current(this)!=session){finish();return;}start();}
    @Override protected void onPause(){foreground=false;release();super.onPause();}
    @Override protected void onDestroy(){release();worker.shutdownNow();super.onDestroy();}
    @Override public void surfaceCreated(@NonNull SurfaceHolder holder){start();}
    @Override public void surfaceChanged(@NonNull SurfaceHolder holder,int format,int width,int height){start();}
    @Override public void surfaceDestroyed(@NonNull SurfaceHolder holder){release();}
    @Override public void onRequestPermissionsResult(int code,@NonNull String[] permissions,@NonNull int[] results){
        super.onRequestPermissionsResult(code,permissions,results);if(code==1&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)start();
        else if(status!=null)status.setText(R.string.qr_camera_error);
    }
}
