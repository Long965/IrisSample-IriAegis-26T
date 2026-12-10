package com.iritech.irissample;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.google.gson.JsonObject;
import com.iritech.irissample.sync.model.SyncChange;
/** Immutable base per outbox row, independent of future pulls and local edits. */
public final class SyncVersionStore {
    private SyncVersionStore() {}
    public static void install(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_student_versions(uuid TEXT PRIMARY KEY,seq INTEGER NOT NULL,snapshot TEXT)");
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_student_bases(change_id TEXT PRIMARY KEY,seq INTEGER NOT NULL,snapshot TEXT,profile_tracked INTEGER NOT NULL DEFAULT 0)");
        boolean tracked=false;try(Cursor columns=db.rawQuery("PRAGMA table_info(sync_student_bases)",null)){while(columns.moveToNext())if("profile_tracked".equals(columns.getString(1)))tracked=true;}
        if(!tracked)db.execSQL("ALTER TABLE sync_student_bases ADD COLUMN profile_tracked INTEGER NOT NULL DEFAULT 0");
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_student_protected(uuid TEXT PRIMARY KEY)");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS sync_track_protected_student BEFORE UPDATE ON students WHEN (SELECT is_suppressed FROM sync_state WHERE id=1)=0 AND OLD.uuid IS NOT NULL AND "
            +"(OLD.photo_path IS NOT NEW.photo_path OR OLD.embedding IS NOT NEW.embedding OR OLD.embedding_512 IS NOT NEW.embedding_512 OR OLD.checkin_password IS NOT NEW.checkin_password OR OLD.deleted_at IS NOT NEW.deleted_at) "
            +"BEGIN INSERT OR IGNORE INTO sync_student_protected(uuid) VALUES(OLD.uuid); END");
        db.execSQL("DROP TRIGGER IF EXISTS sync_capture_student_base");
        db.execSQL("CREATE TRIGGER sync_capture_student_base AFTER INSERT ON sync_outbox WHEN NEW.table_name='students' BEGIN "
            +"INSERT OR IGNORE INTO sync_student_bases(change_id,seq,snapshot,profile_tracked) VALUES(NEW.change_id,"
            +"COALESCE((SELECT seq FROM sync_student_versions WHERE uuid=NEW.uuid),CASE WHEN NEW.operation='INSERT' THEN 0 ELSE -1 END),"
            +"(SELECT snapshot FROM sync_student_versions WHERE uuid=NEW.uuid),CASE WHEN EXISTS(SELECT 1 FROM sync_student_protected WHERE uuid=NEW.uuid) THEN 2 ELSE 1 END); "
            +"DELETE FROM sync_student_protected WHERE uuid=NEW.uuid; END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS sync_remove_student_base AFTER DELETE ON sync_outbox BEGIN DELETE FROM sync_student_bases WHERE change_id=OLD.change_id; END");
    }
    public static long base(SQLiteDatabase db,String id) {
        try(Cursor c=db.rawQuery("SELECT seq FROM sync_student_bases WHERE change_id=?",new String[]{id})) { return c.moveToFirst()?c.getLong(0):-1; }
    }
    public static boolean profileOnly(SQLiteDatabase db,String id){try(Cursor c=db.rawQuery("SELECT profile_tracked FROM sync_student_bases WHERE change_id=?",new String[]{id})){return c.moveToFirst()&&c.getInt(0)==1;}}
    public static JsonObject fields(JsonObject payload) {
        JsonObject result=new JsonObject();
        for(String key:new String[]{"full_name","email","phone"}) if(payload.has(key))result.add(key,payload.get(key).deepCopy());
        return result;
    }
    public static void remember(SQLiteDatabase db,SyncChange change) {
        if(!"students".equals(change.getTableName())||change.getSeq()==null||change.getSeq()<1||change.getUuid()==null)return;
        try(Cursor pending=db.rawQuery("SELECT 1 FROM sync_deferred WHERE seq=?",new String[]{String.valueOf(change.getSeq())})) {if(pending.moveToFirst())return;}
        ContentValues value=new ContentValues();value.put("uuid",change.getUuid());value.put("seq",change.getSeq());
        if(change.getPayload()!=null)value.put("snapshot",fields(change.getPayload()).toString());
        db.insertWithOnConflict("sync_student_versions",null,value,SQLiteDatabase.CONFLICT_REPLACE);
    }
}
