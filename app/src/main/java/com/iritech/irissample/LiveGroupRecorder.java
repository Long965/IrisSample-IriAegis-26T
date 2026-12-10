package com.iritech.irissample;
import android.content.Context;
import java.util.*;
/** All-or-nothing Local transaction. Caller must supply fresh gate evidence in its worker. */
final class LiveGroupRecorder {
    static boolean record(Context c,GroupFaceRepository repository,List<String> ids){
        return record(c,repository,ids,()->true);
    }
    static boolean record(Context c,GroupFaceRepository repository,List<String> ids,CsvDocumentTransfer.Guard lifecycle){
        if(ids==null||ids.isEmpty()||ids.size()>5||new HashSet<>(ids).size()!=ids.size())return false;
        synchronized(DatabaseWriteLock.class){
            if(!repository.authorized()||!lifecycle.active())return false;var db=DatabaseHelper.getInstance(c).getWritableDatabase();db.beginTransaction();
            try{for(String id:ids)if(!lifecycle.active()||!repository.recordVerified(id))return false;
                if(!lifecycle.active()||!repository.authorized())return false;db.setTransactionSuccessful();return true;}
            finally{db.endTransaction();}
        }
    }
}
