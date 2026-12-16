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
    static final class Snapshot {
        final boolean online; final int pending,failed,deferred; final JSONArray history;
        Snapshot(boolean online,int pending,int failed,int deferred,JSONArray history){
            this.online=online;this.pending=pending;this.failed=failed;this.deferred=deferred;this.history=history;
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
            if(!p.isServerMode())return new Snapshot(false,0,0,0,new JSONArray());
            SQLiteDatabase db=DatabaseHelper.getInstance(context).getReadableDatabase();
            int pending=count(db,"SELECT count(*) FROM sync_outbox WHERE status='PENDING'"),failed=count(db,"SELECT count(*) FROM sync_outbox WHERE status='FAILED'"),deferred=count(db,"SELECT count(*) FROM sync_deferred");
            JSONArray history=SyncCenterHistory.read(context,SyncCenterHistory.key(context));require();
            return new Snapshot(true,pending,failed,deferred,history);
        }
    }
    static int count(SQLiteDatabase db,String sql){try(Cursor c=db.rawQuery(sql,null)){return c.moveToFirst()?c.getInt(0):0;}}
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
