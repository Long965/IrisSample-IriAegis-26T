package com.iritech.irissample;

import android.content.*;
import android.os.Bundle;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import java.io.*;
import java.util.*;

public class AttendancePdfActivity extends AppCompatActivity {
    private AttendancePdfRepository repository;
    private EditText school,period,from,to,threshold,reportId;
    private TextView status;
    private Button generate,checksum,verify;
    private final List<EditText> inputs=new ArrayList<>();
    private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean busy;
    private volatile boolean destroyed;
    private int generation;
    private byte[] pendingPdf;
    private AttendancePdfSnapshot pendingSnapshot;
    private String lastId,lastDigest;
    private static final int SAVE_PDF=81,SAVE_CHECKSUM=82,VERIFY=83;
    static Intent intent(Context context,String subject){return new Intent(context,AttendancePdfActivity.class).putExtra("subject_id",subject)
            .putExtra("identity",AttendanceSessionRepository.identity(context));}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        Bundle identity=getIntent().getBundleExtra("identity");String subject=getIntent().getStringExtra("subject_id");
        if(identity==null){finish();return;}try{repository=createRepository(subject,identity);}catch(IllegalArgumentException error){finish();return;}
        if(!allowed()){finish();return;}
        LinearLayout content=FeatureUi.screen(this,getString(R.string.pdf_title));FeatureUi.text(content,getString(R.string.pdf_notice));
        String[] course=repository.course();FeatureUi.heading(FeatureUi.text(content,subject+" · "+course[0]));
        school=input(content,R.string.pdf_school,100,"");period=input(content,R.string.pdf_period,100,"");
        from=input(content,R.string.pdf_from,10,course[1]);to=input(content,R.string.pdf_to,10,course[2]);
        threshold=input(content,R.string.insights_threshold,5,"20");
        status=FeatureUi.text(content,"");FeatureUi.status(status);
        generate=FeatureUi.button(content,getString(R.string.pdf_generate));generate.setOnClickListener(v->generate());
        checksum=FeatureUi.button(content,getString(R.string.pdf_checksum));checksum.setEnabled(false);checksum.setOnClickListener(v->chooseChecksum());
        FeatureUi.heading(FeatureUi.text(content,getString(R.string.pdf_verify_title)));
        FeatureUi.text(content,getString(R.string.pdf_verify_notice));reportId=input(content,R.string.pdf_report_id,36,"");
        verify=FeatureUi.button(content,getString(R.string.pdf_verify));verify.setOnClickListener(v->{
            if(!allowed()||busy)return;
            try{reportId.setText(UUID.fromString(reportId.getText().toString().trim()).toString());
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE),VERIFY);setBusy(true);
            }catch(IllegalArgumentException error){reportId.setError(getString(R.string.pdf_report_id));}
            catch(ActivityNotFoundException error){status.setText(R.string.pdf_error);}
        });
        if(saved!=null){school.setText(saved.getString("school",""));period.setText(saved.getString("period",""));from.setText(saved.getString("from",course[1]));
            to.setText(saved.getString("to",course[2]));threshold.setText(saved.getString("threshold","20"));reportId.setText(saved.getString("report_id",""));}
    }
    protected AttendancePdfRepository createRepository(String subject,Bundle identity){return new AttendancePdfRepository(this,subject,identity);}
    private boolean allowed(){return !destroyed&&!isFinishing()&&repository!=null&&repository.authorized();}
    private EditText input(LinearLayout content,int label,int length,String value){TextView title=FeatureUi.text(content,getString(label));FeatureUi.label(title);
        EditText field=new EditText(this);field.setId(android.view.View.generateViewId());title.setLabelFor(field.getId());field.setSaveEnabled(false);field.setSingleLine(true);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(length)});field.setText(value==null?"":value);FeatureUi.input(field);content.addView(field);inputs.add(field);return field;}
    private void setBusy(boolean value){busy=value;for(EditText input:inputs)input.setEnabled(!value);generate.setEnabled(!value);verify.setEnabled(!value);checksum.setEnabled(!value&&lastDigest!=null);}
    private void generate(){
        if(!allowed()||busy)return;
        final String issuer=school.getText().toString().trim(),label=period.getText().toString().trim(),start=from.getText().toString().trim(),end=to.getText().toString().trim();
        final double cutoff;
        try{AttendancePdfSnapshot.date(start);AttendancePdfSnapshot.date(end);if(!start.isEmpty()&&!end.isEmpty()&&start.compareTo(end)>0)throw new IllegalArgumentException();
            cutoff=Double.parseDouble(threshold.getText().toString().trim());if(Double.isNaN(cutoff)||cutoff<1||cutoff>100)throw new IllegalArgumentException();
        }catch(IllegalArgumentException error){status.setText(R.string.pdf_invalid);return;}
        clearPending();setBusy(true);status.setText(R.string.pdf_loading);int request=++generation;
        worker.execute(()->{
            AttendancePdfSnapshot snapshot=null;byte[] bytes=null;
            try{snapshot=repository.load(issuer,label,start,end,cutoff);bytes=new AttendancePdfRenderer(getApplicationContext(),snapshot,()->allowed()&&request==generation).render();}
            catch(IOException|RuntimeException ignored){}
            AttendancePdfSnapshot ready=snapshot;byte[] pdf=bytes;
            handler.post(()->{if(!allowed()||request!=generation){if(pdf!=null)Arrays.fill(pdf,(byte)0);return;}
                if(pdf==null){setBusy(false);status.setText(R.string.pdf_error);return;}
                pendingSnapshot=ready;pendingPdf=pdf;
                try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_TITLE,"attendance_"+ready.id+".pdf"),SAVE_PDF);}
                catch(ActivityNotFoundException error){clearPending();setBusy(false);status.setText(R.string.pdf_error);}
            });
        });
    }
    private void chooseChecksum(){if(!allowed()||busy||lastDigest==null)return;
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_TITLE,"attendance_"+lastId+".pdf.sha256"),SAVE_CHECKSUM);setBusy(true);}
        catch(ActivityNotFoundException error){status.setText(R.string.pdf_error);}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);if(code!=SAVE_PDF&&code!=SAVE_CHECKSUM&&code!=VERIFY)return;
        if(!allowed())return;
        if(result!=RESULT_OK||data==null||data.getData()==null){clearPending();setBusy(false);status.setText(R.string.pdf_cancelled);return;}
        android.net.Uri uri=data.getData();
        if(code==SAVE_PDF){
            byte[] pdf=pendingPdf;AttendancePdfSnapshot snapshot=pendingSnapshot;pendingPdf=null;pendingSnapshot=null;
            if(pdf==null||snapshot==null){setBusy(false);status.setText(R.string.pdf_cancelled);return;}
            worker.execute(()->{boolean success=false;String digest=null;
                try{AttendancePdfTransfer.write(getApplicationContext(),repository,snapshot,pdf,()->getContentResolver().openOutputStream(uri,"w"),this::allowed);digest=AttendancePdfSnapshot.sha256(pdf);success=true;}
                catch(IOException|RuntimeException ignored){}finally{Arrays.fill(pdf,(byte)0);}
                boolean done=success;String hash=digest;handler.post(()->{if(!allowed())return;
                    if(done){lastId=snapshot.id;lastDigest=hash;reportId.setText(lastId);status.setText(getString(R.string.pdf_saved,lastId,hash));}
                    else status.setText(R.string.pdf_error);setBusy(false);});
            });
        }else if(code==SAVE_CHECKSUM){String id=lastId,digest=lastDigest;
            worker.execute(()->{boolean success=false;try{AttendancePdfTransfer.checksum(getApplicationContext(),repository,id,digest,
                    ()->getContentResolver().openOutputStream(uri,"w"),this::allowed);success=true;}catch(IOException|RuntimeException ignored){}
                boolean done=success;handler.post(()->{if(allowed()){setBusy(false);status.setText(done?R.string.pdf_checksum_saved:R.string.pdf_error);}});});
        }else{String id=reportId.getText().toString().trim();
            worker.execute(()->{AttendancePdfRegistry.Verdict verdict=null;
                try(InputStream in=getContentResolver().openInputStream(uri)){verdict=new AttendancePdfRegistry(getApplicationContext(),repository).verify(id,in,this::allowed);}
                catch(IOException|RuntimeException ignored){}
                AttendancePdfRegistry.Verdict ready=verdict;handler.post(()->{if(!allowed())return;setBusy(false);
                    status.setText(ready==null?R.string.pdf_error:ready==AttendancePdfRegistry.Verdict.MATCH?R.string.pdf_match:
                            ready==AttendancePdfRegistry.Verdict.DIFFERENT?R.string.pdf_different:R.string.pdf_unknown);});});
        }
    }
    private void clearPending(){if(pendingPdf!=null){Arrays.fill(pendingPdf,(byte)0);pendingPdf=null;}pendingSnapshot=null;}
    @Override protected void onResume(){super.onResume();if(repository!=null&&!allowed())finish();}
    @Override protected void onSaveInstanceState(Bundle state){if(school!=null){state.putString("school",school.getText().toString());state.putString("period",period.getText().toString());
        state.putString("from",from.getText().toString());state.putString("to",to.getText().toString());state.putString("threshold",threshold.getText().toString());state.putString("report_id",reportId.getText().toString());}super.onSaveInstanceState(state);}
    @Override protected void onDestroy(){destroyed=true;generation++;clearPending();worker.shutdownNow();super.onDestroy();}
}
