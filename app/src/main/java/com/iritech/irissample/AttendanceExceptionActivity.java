package com.iritech.irissample;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.Bundle;
import android.provider.MediaStore;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import java.util.*;

/** Staff-supervised Local requests; no remote Student submission or automatic face replacement. */
public class AttendanceExceptionActivity extends AppCompatActivity {
    private AttendanceExceptionRepository repository;
    private String subject;
    private EditText student, reason;
    private Spinner kind;
    private TextView status;
    private LinearLayout rows;
    private byte[] photo;
    private int offset;
    private boolean busy;
    private AttendanceContextGuard.Monitor monitor;
    private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private AlertDialog detail;
    private Bitmap shown;
    static Intent intent(Context context,String subject) {
        return new Intent(context,AttendanceExceptionActivity.class).putExtra("subject_id",subject)
                .putExtra("identity",ExistingStudentEnrollmentRepository.identity(context));
    }
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        subject=getIntent().getStringExtra("subject_id"); Bundle identity=getIntent().getBundleExtra("identity");
        if(identity==null){finish();return;}
        repository=new AttendanceExceptionRepository(this,subject,identity);if(!allowed()){finish();return;}
        LinearLayout content=FeatureUi.screen(this,getString(R.string.exception_title));
        FeatureUi.explain(FeatureUi.text(content,getString(R.string.exception_notice)));
        student=input(content,R.string.exception_student,80);reason=input(content,R.string.exception_reason,1000);
        FeatureUi.label(FeatureUi.text(content,getString(R.string.exception_kind)));
        kind=new Spinner(this); FeatureUi.spinner(kind);
        ArrayAdapter<CharSequence> adapter=ArrayAdapter.createFromResource(this,R.array.exception_kinds,R.layout.item_instructor_selected);
        adapter.setDropDownViewResource(R.layout.item_instructor_dropdown);kind.setAdapter(adapter);content.addView(kind);
        FeatureUi.button(content,getString(R.string.exception_photo)).setOnClickListener(v -> capture());
        FeatureUi.button(content,getString(R.string.exception_submit)).setOnClickListener(v -> submit());
        FeatureUi.button(content,getString(R.string.context_title)).setOnClickListener(v -> {if(allowed())startActivity(AttendanceContextActivity.intent(this,subject));});
        status=FeatureUi.text(content,"");FeatureUi.status(status);
        FeatureUi.button(content,getString(R.string.session_reload)).setOnClickListener(v -> load());
        FeatureUi.button(content,getString(R.string.exception_previous)).setOnClickListener(v -> {if(!busy && offset>=50){offset-=50;load();}});
        FeatureUi.button(content,getString(R.string.exception_next)).setOnClickListener(v -> {if(!busy && rows.getChildCount()>=50){offset+=50;load();}});
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);content.addView(rows);load();
    }
    private boolean allowed(){return !isFinishing()&&!isDestroyed()&&repository!=null&&repository.authorized();}
    private EditText input(LinearLayout parent,int label,int max) {
        TextView text=FeatureUi.text(parent,getString(label));FeatureUi.label(text);
        EditText value=new EditText(this);value.setId(android.view.View.generateViewId());text.setLabelFor(value.getId());
        value.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        value.setSaveEnabled(false);FeatureUi.input(value);parent.addView(value);return value;
    }
    private void capture(){
        if(!allowed()||busy||!AttendanceContextGuard.require(this,subject))return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},71);return;}
        clearPhoto();
        try{startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE),72);}
        catch(ActivityNotFoundException|SecurityException error){status.setText(R.string.exception_error);}
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        if(code==71 && allowed() && checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)capture();
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);if(code!=72)return;
        if(!allowed()||result!=RESULT_OK||data==null||data.getExtras()==null)return;
        Object value=data.getExtras().get("data");if(!(value instanceof Bitmap)){status.setText(R.string.exception_error);return;}
        Bitmap original=(Bitmap)value,small=original;
        try{
            if(original.getWidth()<32||original.getHeight()<32||(long)original.getWidth()*original.getHeight()>4000000)throw new IllegalArgumentException();
            double ratio=Math.min(1,1024d/Math.max(original.getWidth(),original.getHeight()));
            if(ratio<1)small=Bitmap.createScaledBitmap(original,(int)(original.getWidth()*ratio),(int)(original.getHeight()*ratio),true);
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();small.compress(Bitmap.CompressFormat.JPEG,80,out);
            byte[] bytes=out.toByteArray();if(bytes.length>262144||bytes.length<100)throw new IllegalArgumentException();
            clearPhoto();photo=bytes;status.setText(R.string.exception_photo_ready);
        }catch(RuntimeException error){status.setText(R.string.exception_error);}
        finally{if(small!=original)small.recycle();original.recycle();}
    }
    private void clearPhoto(){if(photo!=null){Arrays.fill(photo,(byte)0);photo=null;}}
    private void submit(){
        if(!allowed()||busy)return;if(photo==null){status.setText(R.string.exception_need_photo);return;}
        String id=student.getText().toString().trim(),why=reason.getText().toString().trim();
        String type=kind.getSelectedItemPosition()==0?AttendanceExceptionRepository.ATTENDANCE:AttendanceExceptionRepository.FACE_UPDATE;
        byte[] evidence=photo.clone();busy=true;
        worker.execute(() -> {
            boolean success=false;try{repository.submit(id,type,why,evidence);success=true;}catch(RuntimeException ignored){}finally{Arrays.fill(evidence,(byte)0);}
            boolean done=success;handler.post(() -> {if(!allowed())return;busy=false;
                status.setText(done?R.string.exception_submitted:R.string.exception_error);
                if(done){clearPhoto();reason.setText("");offset=0;load();}
            });
        });
    }
    private void load(){
        if(!allowed()||busy)return;busy=true;
        worker.execute(() -> {
            List<AttendanceExceptionRepository.Row> result=null;try{result=repository.list(offset);}catch(RuntimeException ignored){}
            List<AttendanceExceptionRepository.Row> ready=result;
            handler.post(() -> {if(!allowed())return;busy=false;rows.removeAllViews();
                if(ready==null){status.setText(R.string.exception_error);return;}
                if(ready.isEmpty())FeatureUi.text(rows,getString(R.string.exception_empty));
                for(var row:ready){
                    String label=row.student+" · "+row.day+" · "+getString(AttendanceExceptionRepository.ATTENDANCE.equals(row.kind)?R.string.exception_attendance:R.string.exception_face)
                            +" · "+getString("PENDING".equals(row.status)?R.string.exception_pending:"APPROVED".equals(row.status)?R.string.exception_approved:R.string.exception_rejected);
                    FeatureUi.button(rows,label).setOnClickListener(v -> detail(row));
                }
            });
        });
    }
    private void detail(AttendanceExceptionRepository.Row row){
        if(!allowed()||busy)return;busy=true;
        worker.execute(() -> {
            byte[] bytes=null;try{bytes=repository.evidence(row.id);}catch(RuntimeException ignored){}
            byte[] ready=bytes;handler.post(() -> {
                if(!allowed()){if(ready!=null)Arrays.fill(ready,(byte)0);return;}busy=false;
                if(ready==null){status.setText(R.string.exception_error);return;}
                closeDetail();shown=BitmapFactory.decodeByteArray(ready,0,ready.length);Arrays.fill(ready,(byte)0);
                LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
                FeatureUi.text(body,row.id+"\n"+row.student+" · "+row.day+"\n"+row.reason);
                ImageView image=new ImageView(this);image.setAdjustViewBounds(true);image.setImageBitmap(shown);
                image.setContentDescription(getString(R.string.exception_evidence));body.addView(image,new LinearLayout.LayoutParams(-1,FeatureUi.dp(this,200)));
                AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(R.string.exception_review);
                if("PENDING".equals(row.status)){
                    EditText note=input(body,R.string.exception_decision_note,1000);
                    dialog.setPositiveButton(R.string.exception_approve,(d,w)->confirm(row,true,note.getText().toString()));
                    dialog.setNegativeButton(R.string.exception_reject,(d,w)->confirm(row,false,note.getText().toString()));
                    dialog.setNeutralButton(android.R.string.cancel,null);
                }else{
                    FeatureUi.text(body,row.note+"\n"+getString(R.string.exception_decider)+row.actor);
                    dialog.setNegativeButton(android.R.string.cancel,null);
                    if("APPROVED".equals(row.status)&&AttendanceExceptionRepository.FACE_UPDATE.equals(row.kind))
                        dialog.setPositiveButton(R.string.exception_reenroll,(d,w)->{
                            if(allowed()&&AccessPolicy.canEditStudent(DatabaseHelper.getInstance(this),subject,row.student))
                                startActivity(new Intent(this,AddStudentActivity.class).putExtra("student_id",row.student).putExtra("subject_id",subject));
                        });
                }
                ScrollView scroll=new ScrollView(this);scroll.addView(body);detail=dialog.setView(scroll).create();
                detail.setOnDismissListener(d -> {if(shown!=null){shown.recycle();shown=null;}});detail.show();
            });
        });
    }
    private void confirm(AttendanceExceptionRepository.Row row,boolean approve,String note){
        if(!allowed()||busy)return;
        new AlertDialog.Builder(this).setMessage(approve?R.string.exception_confirm_approve:R.string.exception_confirm_reject)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                    if(!allowed()||busy)return;busy=true;
                    worker.execute(() -> {boolean success=false;try{repository.decide(row.id,approve,note);success=true;}catch(RuntimeException ignored){}
                        boolean done=success;handler.post(() -> {if(!allowed())return;busy=false;
                            status.setText(done?R.string.exception_decided:R.string.exception_error);load();});});
                }).show();
    }
    private void closeDetail(){if(detail!=null){detail.dismiss();detail=null;}}
    @Override protected void onResume(){super.onResume();if(repository!=null){if(!allowed()){finish();return;}monitor=new AttendanceContextGuard.Monitor(this,subject);}}
    @Override protected void onPause(){if(monitor!=null){monitor.close();monitor=null;}closeDetail();super.onPause();}
    @Override protected void onDestroy(){closeDetail();clearPhoto();worker.shutdown();super.onDestroy();}
}
