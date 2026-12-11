package com.iritech.irissample;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.Bundle;
import android.provider.MediaStore;
import android.widget.*;
import androidx.appcompat.app.*;
import com.google.gson.*;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;
import retrofit2.*;
import retrofit2.converter.gson.GsonConverterFactory;

/** Reviewable cross-device workflows; all identity comes from current scoped session. */
public class CrossDeviceActivity extends AppCompatActivity {
    private StudentSession student;
    private AttendanceSessionRepository staff;
    private CollaborationApi api;
    private String subject;
    private LinearLayout content,rows;
    private TextView message;
    private boolean active,busy;
    private int epoch;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private retrofit2.Call<?> pending;
    private byte[] photo;
    private String requestId=UUID.randomUUID().toString();
    private JsonObject chosen;
    private EditText reason;
    private Spinner kind;
    private AlertDialog dialog;
    private Bitmap shown;

    static Intent intent(Context c,String subject){return new Intent(c,CrossDeviceActivity.class).putExtra("subject_id",subject).putExtra("identity",AttendanceSessionRepository.identity(c));}
    static Intent studentIntent(Context c){return new Intent(c,CrossDeviceActivity.class).putExtra("student_mode",true);}
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        try {
            if(getIntent().getBooleanExtra("student_mode",false)) {
                student=StudentSession.current(this);if(student==null){finish();return;}
                OkHttpClient client=student.client.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                    .addInterceptor(chain->{if(StudentSession.current(this)!=student)throw new java.io.IOException("Session changed");return chain.proceed(chain.request());}).build();
                api=new Retrofit.Builder().baseUrl(student.server).client(client).addConverterFactory(GsonConverterFactory.create()).build().create(CollaborationApi.class);
            } else {
                subject=getIntent().getStringExtra("subject_id");Bundle identity=getIntent().getBundleExtra("identity");if(identity==null){finish();return;}
                staff=createStaffRepository(subject,identity);api=staff.collaboration();
            }
        }catch(RuntimeException invalid){finish();return;}
        content=FeatureUi.screen(this,getString(R.string.cross_title));
        FeatureUi.explain(FeatureUi.text(content,getString(student!=null?R.string.cross_student_notice:R.string.cross_staff_notice)));
        message=FeatureUi.text(content,"");FeatureUi.status(message);
        if(student!=null) {
            FeatureUi.button(content,getString(R.string.cross_new_request)).setOnClickListener(v->sessions(0));
            FeatureUi.button(content,getString(R.string.cross_my_requests)).setOnClickListener(v->exceptions(0));
        } else {
            FeatureUi.button(content,getString(R.string.cross_reviews)).setOnClickListener(v->exceptions(0));
            FeatureUi.button(content,getString(R.string.cross_import)).setOnClickListener(v->teacherSessions(1));
            FeatureUi.button(content,getString(R.string.cross_queue)).setOnClickListener(v->queue());
            FeatureUi.button(content,getString(R.string.cross_merge)).setOnClickListener(v->conflicts());
        }
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);content.addView(rows);
    }
    private boolean allowed(){return !isFinishing()&&!isDestroyed()&&(student!=null?StudentSession.current(this)==student:staff!=null&&staff.authorized());}
    protected AttendanceSessionRepository createStaffRepository(String subject,Bundle identity){return new AttendanceSessionRepository(this,subject,identity);}
    private interface Show<T>{void show(T value) throws Exception;}
    private <T> void call(retrofit2.Call<T> request,Show<T> show){
        if(!active||busy||!allowed())return;busy=true;int run=epoch;pending=request;message.setText(R.string.cross_loading);
        worker.execute(()->{
            retrofit2.Response<T> reply=null;try{reply=request.execute();}catch(Exception ignored){}
            retrofit2.Response<T> answer=reply;
            runOnUiThread(()->{if(pending==request)pending=null;if(!active||run!=epoch||!allowed()){if(answer!=null&&answer.body() instanceof ResponseBody)((ResponseBody)answer.body()).close();return;}
                busy=false;
                if(answer==null||!answer.isSuccessful()||answer.body()==null){message.setText(answer!=null&&answer.code()==409?R.string.cross_conflict:R.string.cross_error);return;}
                try{message.setText("");show.show(answer.body());}catch(Exception invalid){message.setText(R.string.cross_error);}
            });
        });
    }
    private EditText input(LinearLayout parent,int label,int maximum) {
        TextView title=FeatureUi.text(parent,getString(label));FeatureUi.label(title);EditText value=new EditText(this);value.setId(android.view.View.generateViewId());title.setLabelFor(value.getId());
        value.setSaveEnabled(false);value.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maximum)});FeatureUi.input(value);parent.addView(value);return value;
    }
    private static String text(JsonObject value,String key){JsonElement e=value.get(key);return e==null||e.isJsonNull()?"":e.getAsString();}
    private void exceptions(int offset){
        call(student!=null?api.ownExceptions(offset):api.exceptions(subject,offset),body->{
            rows.removeAllViews();JsonArray list=body.getAsJsonArray("items");if(list.size()==0)FeatureUi.text(rows,getString(R.string.cross_empty));
            for(JsonElement e:list){JsonObject r=e.getAsJsonObject();
                String label=text(r,"student_id")+" · "+text(r,"session_id")+"\n"+getString("FACE_UPDATE".equals(text(r,"kind"))?R.string.exception_face:R.string.exception_attendance)+" · "+status(text(r,"status"));
                FeatureUi.text(rows,label+"\n"+text(r,"reason")+"\n"+text(r,"note"));
                if(student==null){FeatureUi.button(rows,getString(R.string.cross_evidence)).setOnClickListener(v->evidence(r));
                    if("PENDING".equals(text(r,"status")))FeatureUi.button(rows,getString(R.string.cross_decide)).setOnClickListener(v->review(r));
                    else if("APPROVED".equals(text(r,"status"))&&"FACE_UPDATE".equals(text(r,"kind")))FeatureUi.button(rows,getString(R.string.exception_reenroll)).setOnClickListener(v->{
                        if(allowed()&&AccessPolicy.canEditStudent(DatabaseHelper.getInstance(this),subject,text(r,"student_id")))startActivity(new Intent(this,AddStudentActivity.class).putExtra("student_id",text(r,"student_id")).putExtra("subject_id",subject));
                    });}
            }
            if(offset>0)FeatureUi.button(rows,getString(R.string.exception_previous)).setOnClickListener(v->exceptions(offset-20));
            if(body.get("has_more").getAsBoolean())FeatureUi.button(rows,getString(R.string.exception_next)).setOnClickListener(v->exceptions(offset+20));
        });
    }
    private String status(String value){return getString("APPROVED".equals(value)?R.string.exception_approved:"REJECTED".equals(value)?R.string.exception_rejected:R.string.exception_pending);}
    private void sessions(int offset){call(api.ownSessions(offset,20),body->{
        if(!student.studentId.equals(text(body,"student_id")))throw new SecurityException();rows.removeAllViews();
        FeatureUi.text(rows,getString(R.string.cross_choose_session));
        for(JsonElement e:body.getAsJsonArray("items")){JsonObject r=e.getAsJsonObject();if(!"OPEN".equals(text(r,"state")))continue;
            FeatureUi.button(rows,text(r,"subject_name")+" · "+text(r,"title")+"\n"+text(r,"starts_at")).setOnClickListener(v->form(r));}
        if(offset>0)FeatureUi.button(rows,getString(R.string.exception_previous)).setOnClickListener(v->sessions(offset-20));
        if(body.get("has_more").getAsBoolean())FeatureUi.button(rows,getString(R.string.exception_next)).setOnClickListener(v->sessions(offset+20));
    });}
    private void form(JsonObject session){
        if(!allowed()||busy)return;clearPhoto();chosen=session.deepCopy();requestId=UUID.randomUUID().toString();rows.removeAllViews();
        FeatureUi.text(rows,text(session,"subject_name")+" · "+text(session,"title")+"\n"+getString(R.string.cross_photo_notice));
        kind=new Spinner(this);FeatureUi.spinner(kind);ArrayAdapter<CharSequence> a=ArrayAdapter.createFromResource(this,R.array.exception_kinds,R.layout.item_instructor_selected);a.setDropDownViewResource(R.layout.item_instructor_dropdown);kind.setAdapter(a);rows.addView(kind);
        reason=input(rows,R.string.exception_reason,1000);
        FeatureUi.button(rows,getString(R.string.exception_photo)).setOnClickListener(v->capture());
        FeatureUi.button(rows,getString(R.string.exception_submit)).setOnClickListener(v->submit());
    }
    private void capture(){if(!allowed()||busy)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},81);return;}
        try{startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE),82);}catch(ActivityNotFoundException|SecurityException error){message.setText(R.string.cross_error);}
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){super.onRequestPermissionsResult(code,permissions,grants);if(code==81&&allowed()&&checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)capture();}
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);if(code!=82||result!=RESULT_OK||!allowed()||chosen==null||data==null||data.getExtras()==null)return;
        Object value=data.getExtras().get("data");if(!(value instanceof Bitmap))return;Bitmap bitmap=(Bitmap)value;
        try{if(bitmap.getWidth()<32||bitmap.getHeight()<32||bitmap.getWidth()>1024||bitmap.getHeight()>1024)throw new IllegalArgumentException();
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.JPEG,80,out);byte[] bytes=out.toByteArray();if(bytes.length<100||bytes.length>262144)throw new IllegalArgumentException();
            clearPhoto();photo=bytes;message.setText(R.string.exception_photo_ready);
        }catch(RuntimeException invalid){message.setText(R.string.cross_error);}finally{bitmap.recycle();}
    }
    private static RequestBody part(String value){return RequestBody.create(MediaType.parse("text/plain; charset=utf-8"),value);}
    private void submit(){if(!allowed()||busy||photo==null||chosen==null||reason.getText().toString().trim().length()<10){message.setText(R.string.cross_form_error);return;}
        String type=kind.getSelectedItemPosition()==0?"ATTENDANCE":"FACE_UPDATE";
        call(api.submit(part(requestId),part(text(chosen,"subject_id")),part(text(chosen,"session_id")),part(type),part(reason.getText().toString().trim()),
            MultipartBody.Part.createFormData("photo","evidence.jpg",RequestBody.create(MediaType.parse("image/jpeg"),photo.clone()))),body->{
                if(!requestId.equals(text(body,"request_id"))||!student.studentId.equals(text(body,"student_id")))throw new SecurityException();
                clearPhoto();chosen=null;exceptions(0);
            });
    }
    private void evidence(JsonObject row){call(api.evidence(subject,text(row,"request_id")),body->{
        try(ResponseBody response=body){if(response.contentLength()>262144)throw new IllegalArgumentException();
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buffer=new byte[8192];int count;
            try(java.io.InputStream stream=response.byteStream()){while((count=stream.read(buffer))!=-1){if(out.size()+count>262144)throw new IllegalArgumentException();out.write(buffer,0,count);}}
            byte[] bytes=out.toByteArray();BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
            if(bounds.outWidth<32||bounds.outHeight<32||bounds.outWidth>1024||bounds.outHeight>1024)throw new IllegalArgumentException();
            if(shown!=null)shown.recycle();shown=BitmapFactory.decodeByteArray(bytes,0,bytes.length);Arrays.fill(bytes,(byte)0);if(shown==null)throw new IllegalArgumentException();
            ImageView image=new ImageView(this);image.setAdjustViewBounds(true);image.setImageBitmap(shown);
            dialog=new AlertDialog.Builder(this).setTitle(R.string.cross_evidence).setView(image).setPositiveButton(android.R.string.ok,null).create();
            Bitmap current=shown;dialog.setOnDismissListener(d->{image.setImageDrawable(null);if(shown==current){shown.recycle();shown=null;}});dialog.show();
        }
    });}
    private void review(JsonObject row){
        AttendanceSessionRepository.Session selected=new AttendanceSessionRepository.Session();selected.session_id=text(row,"session_id");selected.subject_id=subject;
        call(staff.results(selected),results->{
            if(results.session==null||!selected.session_id.equals(results.session.session_id)||!subject.equals(results.session.subject_id))throw new SecurityException();
            int version=0;for(var r:results.results)if(text(row,"student_id").equals(r.student_id)&&r.result!=null)version=r.result.version;
            final int resultVersion=version;LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
            FeatureUi.text(form,getString(R.string.cross_review_notice));EditText note=input(form,R.string.exception_reason,900);
            Spinner outcome=new Spinner(this);FeatureUi.spinner(outcome);outcome.setAdapter(ArrayAdapter.createFromResource(this,R.array.cross_outcomes,R.layout.item_instructor_selected));form.addView(outcome);
            String event=UUID.randomUUID().toString();
            ScrollView scroll=new ScrollView(this);scroll.addView(form);
            dialog=new AlertDialog.Builder(this).setTitle(R.string.cross_decide).setView(scroll).setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.cross_confirm,null).create();
            dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                if(note.getText().toString().trim().length()<10){note.setError(getString(R.string.cross_form_error));return;}
                int choice=outcome.getSelectedItemPosition();JsonObject request=new JsonObject();request.addProperty("event_id",event);request.addProperty("decision",choice==4?"REJECTED":"APPROVED");request.addProperty("note",note.getText().toString().trim());
                request.addProperty("expected_session_version",results.session.version);request.addProperty("expected_result_version",resultVersion);
                if(choice==4||"FACE_UPDATE".equals(text(row,"kind")))request.add("status",JsonNull.INSTANCE);else request.addProperty("status",new String[]{"ON_TIME","LATE","EXCUSED","ABSENT"}[choice]);
                dialog.dismiss();call(api.decide(subject,text(row,"request_id"),request),reply->{if(!text(row,"request_id").equals(text(reply,"request_id")))throw new SecurityException();exceptions(0);});
            }));dialog.show();
        });
    }
    private void teacherSessions(int page){call(staff.list(page),body->{rows.removeAllViews();FeatureUi.text(rows,getString(R.string.cross_choose_session));
        for(var s:body.sessions)if(subject.equals(s.subject_id)&&"OPEN".equals(s.state))FeatureUi.button(rows,s.title+"\n"+s.starts_at).setOnClickListener(v->sources(s));
        if(page>1)FeatureUi.button(rows,getString(R.string.exception_previous)).setOnClickListener(v->teacherSessions(page-1));
        if(page*body.page_size<body.total)FeatureUi.button(rows,getString(R.string.exception_next)).setOnClickListener(v->teacherSessions(page+1));
    });}
    private void sources(AttendanceSessionRepository.Session session){
        if(!allowed()||busy)return;rows.removeAllViews();FeatureUi.text(rows,session.title+" · "+session.starts_at+"\n"+getString(R.string.cross_import_notice));
        FeatureUi.button(rows,getString(R.string.cross_route)).setOnClickListener(v->new AlertDialog.Builder(this).setTitle(R.string.cross_route)
            .setMessage(session.title+"\n"+session.starts_at+"\n"+getString(R.string.cross_route_notice)).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.cross_confirm,(d,w)->{try{LocalAttendanceBridge.route(this,staff,session,true);message.setText(R.string.cross_route_saved);}catch(RuntimeException ex){message.setText(R.string.cross_error);}}).show());
        FeatureUi.button(rows,getString(R.string.cross_stop_route)).setOnClickListener(v->{try{LocalAttendanceBridge.route(this,staff,session,false);message.setText(R.string.cross_route_stopped);}catch(RuntimeException ex){message.setText(R.string.cross_error);}});
        JsonArray records=LocalAttendanceBridge.available(this,subject);Map<CheckBox,JsonElement> checks=new LinkedHashMap<>();
        for(JsonElement e:records){JsonObject r=e.getAsJsonObject();CheckBox box=new CheckBox(this);box.setText(text(r,"student_id")+" · "+text(r,"captured_at")+" · "+text(r,"source_kind"));rows.addView(box);checks.put(box,e);}
        FeatureUi.button(rows,getString(R.string.cross_bind)).setOnClickListener(v->{if(!allowed()||busy)return;JsonArray selected=new JsonArray();for(var e:checks.entrySet())if(e.getKey().isChecked())selected.add(e.getValue());
            new AlertDialog.Builder(this).setTitle(R.string.cross_bind).setMessage(session.title+"\n"+session.starts_at+"\n"+getString(R.string.cross_selected,selected.size()))
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.cross_confirm,(d,w)->{try{LocalAttendanceBridge.bind(this,staff,session,selected);LocalAttendanceBridge.enqueue(this);queue();}catch(RuntimeException ex){message.setText(R.string.cross_error);}}).show();
        });
    }
    private void queue(){if(!allowed()||busy)return;rows.removeAllViews();FeatureUi.text(rows,getString(R.string.cross_queue_notice));
        synchronized(DatabaseWriteLock.class){try(var r=DatabaseHelper.getInstance(this).getReadableDatabase().rawQuery("SELECT event_id,session_id,state FROM local_face_bindings WHERE owner=? AND subject_id=? ORDER BY event_id LIMIT 50",new String[]{LocalAttendanceBridge.owner(this),subject})){
            while(r.moveToNext()){String id=r.getString(0),state=r.getString(2);FeatureUi.text(rows,r.getString(1)+" · "+getString("SYNCED".equals(state)?R.string.cross_synced:"REVIEW".equals(state)?R.string.cross_review_state:"RELEASED".equals(state)?R.string.cross_released:R.string.cross_pending));
                if("REVIEW".equals(state))FeatureUi.button(rows,getString(R.string.cross_unbind)).setOnClickListener(v->new AlertDialog.Builder(this).setMessage(R.string.cross_unbind_notice).setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.cross_confirm,(d,w)->{
                    if(!allowed())return;synchronized(DatabaseWriteLock.class){var db=DatabaseHelper.getInstance(this).getWritableDatabase();db.beginTransaction();try{db.delete("local_face_binding_sources","binding_id=? AND EXISTS(SELECT 1 FROM local_face_bindings WHERE event_id=? AND owner=? AND state='REVIEW')",new String[]{id,id,LocalAttendanceBridge.owner(this)});db.execSQL("UPDATE local_face_bindings SET state='RELEASED' WHERE event_id=? AND owner=? AND state='REVIEW'",new Object[]{id,LocalAttendanceBridge.owner(this)});db.setTransactionSuccessful();}finally{db.endTransaction();}}queue();}).show());
            }
        }}
        FeatureUi.button(rows,getString(R.string.sync_center_now)).setOnClickListener(v->{if(allowed()){LocalAttendanceBridge.enqueue(this);message.setText(R.string.cross_enqueued);}});
        FeatureUi.button(rows,getString(R.string.session_reload)).setOnClickListener(v->queue());
    }
    private void conflicts(){if(!allowed()||busy)return;rows.removeAllViews();FeatureUi.text(rows,getString(R.string.cross_merge_notice));
        try(var c=DatabaseHelper.getInstance(this).getReadableDatabase().rawQuery("SELECT DISTINCT s.student_id,s.full_name FROM students s JOIN enrollments e ON e.student_id=s.student_id JOIN sync_outbox o ON o.uuid=s.uuid AND o.table_name='students' WHERE e.subject_id=? AND s.deleted_at IS NULL ORDER BY s.student_id LIMIT 50",new String[]{subject})){
            while(c.moveToNext()){String id=c.getString(0);FeatureUi.button(rows,c.getString(1)+" · "+id).setOnClickListener(v->merge(id));}
        }
    }
    private void merge(String id){
        final StudentConflictMerge.Edit edit;try{edit=StudentConflictMerge.read(this,subject,id);}catch(RuntimeException ex){message.setText(R.string.cross_merge_unsupported);return;}
        call(api.revision(subject,id),remote->{
            if(!id.equals(text(remote,"student_id"))||!edit.uuid.equals(text(remote,"uuid")))throw new SecurityException();JsonObject fields=remote.getAsJsonObject("fields"),suggested=StudentConflictMerge.suggest(edit.base,edit.local,fields);
            rows.removeAllViews();FeatureUi.text(rows,getString(R.string.cross_merge_review));Map<String,EditText> inputs=new LinkedHashMap<>();
            int i=0;for(String key:StudentConflictMerge.FIELDS){FeatureUi.text(rows,getResources().getStringArray(R.array.cross_profile_fields)[i++]+"\n"+getString(R.string.cross_compare,edit.base==null?getString(R.string.cross_unknown):text(edit.base,key),text(edit.local,key),text(fields,key)));
                EditText field=new EditText(this);field.setSaveEnabled(false);FeatureUi.input(field);field.setText(text(suggested,key));field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(255)});rows.addView(field);inputs.put(key,field);}
            String event=UUID.randomUUID().toString();FeatureUi.button(rows,getString(R.string.cross_confirm_merge)).setOnClickListener(v->{
                if(!allowed()||busy||!StudentConflictMerge.unchanged(this,edit)){message.setText(R.string.cross_conflict);return;}
                JsonObject values=new JsonObject();for(var e:inputs.entrySet()){String value=e.getValue().getText().toString().trim();if(value.isEmpty())values.add(e.getKey(),JsonNull.INSTANCE);else values.addProperty(e.getKey(),value);}
                JsonObject body=new JsonObject();body.addProperty("event_id",event);body.add("expected_seq",remote.get("seq"));body.add("fields",values);
                call(api.merge(subject,id,body),reply->{StudentConflictMerge.apply(this,staff,edit,reply);message.setText(R.string.cross_merged);conflicts();});
            });
        });
    }
    private void clearPhoto(){if(photo!=null){Arrays.fill(photo,(byte)0);photo=null;}}
    @Override protected void onResume(){super.onResume();if(!allowed()){finish();return;}active=true;epoch++;}
    @Override protected void onPause(){active=false;epoch++;busy=false;if(pending!=null)pending.cancel();pending=null;if(dialog!=null)dialog.dismiss();dialog=null;if(shown!=null){shown.recycle();shown=null;}super.onPause();}
    @Override protected void onDestroy(){clearPhoto();worker.shutdownNow();super.onDestroy();}
}
