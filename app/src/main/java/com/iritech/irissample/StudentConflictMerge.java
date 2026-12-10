package com.iritech.irissample;
import android.content.*;
import android.database.Cursor;
import com.google.gson.*;
import java.util.*;

/** Three-way profile merge; conflicting fields require explicit teacher review. */
final class StudentConflictMerge {
    static final String[] FIELDS={"full_name","email","phone"};
    static final class Edit {
        String uuid,student,subject;
        JsonObject local,base;
        final Map<String,String> frozen=new LinkedHashMap<>();
    }
    static JsonObject suggest(JsonObject base,JsonObject local,JsonObject remote) {
        JsonObject out=new JsonObject();
        for(String key:FIELDS) {
            JsonElement l=local.has(key)?local.get(key):JsonNull.INSTANCE,r=remote.has(key)?remote.get(key):JsonNull.INSTANCE;
            JsonElement b=base!=null&&base.has(key)?base.get(key):null;
            out.add(key,b!=null&&Objects.equals(l,b)?r.deepCopy():l.deepCopy());
        }
        return out;
    }
    static Edit read(Context c,String subject,String student) {
        synchronized(DatabaseWriteLock.class) {
            var helper=DatabaseHelper.getInstance(c);if(!AccessPolicy.canEditStudent(helper,subject,student))throw new SecurityException();
            var db=helper.getReadableDatabase();Edit edit=new Edit();edit.student=student;edit.subject=subject;
            try(Cursor s=db.rawQuery("SELECT uuid,full_name,email,phone FROM students WHERE student_id=? AND deleted_at IS NULL",new String[]{student})) {
                if(!s.moveToFirst())throw new IllegalStateException();edit.uuid=s.getString(0);edit.local=new JsonObject();
                for(int i=0;i<FIELDS.length;i++)if(s.isNull(i+1))edit.local.add(FIELDS[i],JsonNull.INSTANCE);else edit.local.addProperty(FIELDS[i],s.getString(i+1));
            }
            try(Cursor r=db.rawQuery("SELECT o.change_id,o.payload,o.operation,o.password_changed,b.snapshot,b.profile_tracked FROM sync_outbox o LEFT JOIN sync_student_bases b ON b.change_id=o.change_id WHERE o.table_name='students' AND o.uuid=? ORDER BY o.change_id",new String[]{edit.uuid})) {
                while(r.moveToNext()) {
                    // Credentials/biometric edits are preserved for the original protected flow.
                    if(!"UPDATE".equals(r.getString(2))||r.getInt(3)!=0||r.getInt(5)!=1)throw new IllegalStateException();
                    if(!r.isNull(1)){
                        JsonObject queued=new JsonParser().parse(r.getString(1)).getAsJsonObject();
                        Set<String> permitted=new HashSet<>(Arrays.asList("student_id","full_name","email","phone","uuid","updated_at","seq"));
                        if(!permitted.containsAll(queued.keySet()))throw new IllegalStateException();
                    }
                    edit.frozen.put(r.getString(0),r.getString(1));
                    if(edit.base==null&&!r.isNull(4))edit.base=new JsonParser().parse(r.getString(4)).getAsJsonObject();
                }
            }
            if(edit.frozen.isEmpty())throw new IllegalStateException();return edit;
        }
    }
    static boolean unchanged(Context c,Edit edit) {
        try{return edit.frozen.equals(read(c,edit.subject,edit.student).frozen);}catch(RuntimeException ex){return false;}
    }
    static void apply(Context c,AttendanceSessionRepository repo,Edit edit,JsonObject response) {
        synchronized(DatabaseWriteLock.class) {
            if(!repo.authorized()||!unchanged(c,edit)||!edit.student.equals(response.get("student_id").getAsString())||!edit.uuid.equals(response.get("uuid").getAsString()))throw new SecurityException();
            long seq=response.get("seq").getAsLong();if(seq<1)throw new IllegalArgumentException();
            JsonObject fields=response.getAsJsonObject("fields");var helper=DatabaseHelper.getInstance(c);var db=helper.getWritableDatabase();db.beginTransaction();
            try {
                helper.applyRemote(()->{
                    ContentValues values=new ContentValues();
                    for(String key:FIELDS){JsonElement value=fields.get(key);if(value==null||value.isJsonNull())values.putNull(key);else values.put(key,value.getAsString());}
                    if(db.update("students",values,"student_id=? AND uuid=?",new String[]{edit.student,edit.uuid})!=1)throw new IllegalStateException();
                });
                for(var row:edit.frozen.entrySet()) {
                    JsonObject patch=SyncVersionStore.fields(fields);patch.addProperty("student_id",edit.student);
                    db.execSQL("UPDATE sync_outbox SET payload=?,status='PENDING',retry_count=0,next_retry_at=0 WHERE change_id=?",new Object[]{patch.toString(),row.getKey()});
                    db.execSQL("INSERT OR REPLACE INTO sync_student_bases(change_id,seq,snapshot,profile_tracked) VALUES(?,?,?,1)",new Object[]{row.getKey(),seq,fields.toString()});
                }
                db.execSQL("INSERT OR REPLACE INTO sync_student_versions(uuid,seq,snapshot) VALUES(?,?,?)",new Object[]{edit.uuid,seq,fields.toString()});
                if(!repo.authorized())throw new SecurityException();db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
    }
}
