package com.iritech.irissample;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import com.google.gson.stream.JsonReader;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.json.JSONArray;
import java.io.*;
import java.util.*;

final class SyncCenterRepository {
    private static long lastAutomaticMs;
    static final class Review {
        final String student,subject,label;
        Review(String student,String subject,String label){this.student=student;this.subject=subject;this.label=label;}
    }
    static final class Snapshot {
        final boolean online; final int pending,failed,deferred; final JSONArray history; final List<Review> reviews;
        Snapshot(boolean online,int pending,int failed,int deferred,JSONArray history,List<Review> reviews){
            this.online=online;this.pending=pending;this.failed=failed;this.deferred=deferred;this.history=history;this.reviews=reviews;
        }
    }
    private final Context context;
    private final ExistingStudentEnrollmentRepository guard;
    SyncCenterRepository(Context c,Bundle identity){context=c.getApplicationContext();guard=new ExistingStudentEnrollmentRepository(c,null,identity);}
    boolean authorized(){return guard.sameIdentity()&&AccessPolicy.can(DatabaseHelper.getInstance(context),AccessPolicy.Action.SUBJECT_LIST,null);}
    private void require(){if(!authorized())throw new SecurityException();}
    Snapshot load(){
        synchronized(DatabaseWriteLock.class){
            require();AndroidSyncPrefs p=new AndroidSyncPrefs(context);
            // Local data is not a server outbox and must never appear as ready to upload.
            if(!p.isServerMode())return new Snapshot(false,0,0,0,new JSONArray(),Collections.emptyList());
            SQLiteDatabase db=DatabaseHelper.getInstance(context).getReadableDatabase();
            int pending=count(db,"SELECT count(*) FROM sync_outbox WHERE status='PENDING'"),failed=count(db,"SELECT count(*) FROM sync_outbox WHERE status='FAILED'"),deferred=count(db,"SELECT count(*) FROM sync_deferred");
            List<Review> reviews=reviews(db);JSONArray history=SyncCenterHistory.read(context,SyncCenterHistory.key(context));require();
            return new Snapshot(true,pending,failed,deferred,history,reviews);
        }
    }
    static int count(SQLiteDatabase db,String sql){try(Cursor c=db.rawQuery(sql,null)){return c.moveToFirst()?c.getInt(0):0;}}
    private List<Review> reviews(SQLiteDatabase db){
        Set<String> uuids=new LinkedHashSet<>();
        // Stream only root identifiers; skip all payload fields (including any biometric content).
        // Bound legacy malformed/large records and review work; never expose JSON or raw errors to UI.
        try(Cursor c=db.rawQuery("SELECT change_json FROM sync_deferred ORDER BY seq DESC LIMIT 200",null)){
            while(c.moveToNext()){
                String text=c.getString(0);if(text==null||text.length()>2_000_000)continue;
                try(JsonReader reader=new JsonReader(new StringReader(text))){
                    String table=null,uuid=null;reader.beginObject();while(reader.hasNext()){
                        String key=reader.nextName();if("table_name".equals(key))table=reader.nextString();else if("uuid".equals(key))uuid=reader.nextString();else reader.skipValue();
                    }reader.endObject();if("students".equals(table)&&uuid!=null&&uuid.length()<=128)uuids.add(uuid);
                }catch(IOException|RuntimeException ignored){}
            }
        }
        List<Review> result=new ArrayList<>();DatabaseHelper helper=DatabaseHelper.getInstance(context);
        for(String uuid:uuids){
            try(Cursor c=db.rawQuery("SELECT s.student_id,s.full_name,e.subject_id FROM students s LEFT JOIN enrollments e ON e.student_id=s.student_id WHERE s.uuid=? AND s.deleted_at IS NULL AND EXISTS (SELECT 1 FROM sync_outbox o WHERE o.table_name='students' AND o.uuid=s.uuid AND o.status IN ('PENDING','FAILED')) ORDER BY e.subject_id",new String[]{uuid})){
                while(c.moveToNext()){
                    String student=c.getString(0),subject=c.getString(2);
                    if(AccessPolicy.canEditStudent(helper,subject,student)){result.add(new Review(student,subject,c.getString(1)));break;}
                }
            }
            if(result.size()>=20)break;
        }
        return result;
    }
    Intent review(Review row){
        synchronized(DatabaseWriteLock.class){require();
            boolean stillPresent=false;for(Review current:load().reviews)if(current.student.equals(row.student)&&Objects.equals(current.subject,row.subject))stillPresent=true;
            if(!stillPresent||!AccessPolicy.canEditStudent(DatabaseHelper.getInstance(context),row.subject,row.student))throw new SecurityException();
            return new Intent(context,AddStudentActivity.class).putExtra("student_id",row.student).putExtra("subject_id",row.subject);
        }
    }
    java.util.UUID sync(){
        synchronized(DatabaseWriteLock.class){require();
            if(!new AndroidSyncPrefs(context).isServerMode())throw new IllegalStateException();
            return com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerImmediateSync(context);
        }
    }
    void autoSync(){
        synchronized(DatabaseWriteLock.class){require();if(!new AndroidSyncPrefs(context).isServerMode())return;
            long now=android.os.SystemClock.elapsedRealtime();if(lastAutomaticMs!=0&&now-lastAutomaticMs<10_000)return;
            sync();lastAutomaticMs=now==0?1:now;
        }
    }
}
