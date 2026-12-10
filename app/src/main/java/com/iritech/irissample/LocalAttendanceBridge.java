package com.iritech.irissample;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.google.gson.*;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.*;

/** Face provenance recorded in the same transaction; no session inferred from a day. */
public final class LocalAttendanceBridge {
    private LocalAttendanceBridge() {}
    static void install(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS local_face_sources(event_id TEXT PRIMARY KEY,student_id TEXT NOT NULL,subject_id TEXT NOT NULL,actor_email TEXT NOT NULL,source_kind TEXT NOT NULL,captured_ms INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS local_face_bindings(event_id TEXT PRIMARY KEY,owner TEXT NOT NULL,subject_id TEXT NOT NULL,session_id TEXT NOT NULL,body TEXT NOT NULL,state TEXT NOT NULL DEFAULT 'PENDING')");
        db.execSQL("CREATE TABLE IF NOT EXISTS local_face_binding_sources(source_id TEXT PRIMARY KEY,binding_id TEXT NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS local_face_routes(route_id TEXT PRIMARY KEY,actor_email TEXT NOT NULL,subject_id TEXT NOT NULL,owner TEXT NOT NULL,server TEXT NOT NULL,session_json TEXT NOT NULL,enabled INTEGER NOT NULL,created_ms INTEGER NOT NULL)");
    }
    static void capture(Context c,SQLiteDatabase db,String student,String subject,String kind) {
        if(new AndroidSyncPrefs(c).isServerMode()||AccessPolicy.email()==null||!("GROUP_FACE".equals(kind)||"KIOSK_FACE".equals(kind)))throw new SecurityException();
        ContentValues value=new ContentValues();value.put("event_id",UUID.randomUUID().toString());value.put("student_id",student);value.put("subject_id",subject);
        value.put("actor_email",AccessPolicy.email());value.put("source_kind",kind);value.put("captured_ms",System.currentTimeMillis());
        db.insertOrThrow("local_face_sources",null,value);
        bindFuture(c,db,value);
    }
    static String owner(Context c) {
        AndroidSyncPrefs p=new AndroidSyncPrefs(c);
        if(!p.isServerMode()||p.getAuthToken()==null||p.getAuthToken().isEmpty()||AccessPolicy.email()==null||p.isScopeInvalid()||p.isAccountTransitionPending())throw new SecurityException();
        return new Gson().toJson(Arrays.asList(p.getServerUrl(),p.getServerAccountId(),p.getScopeSignature(),AccessPolicy.email()));
    }
    static JsonArray available(Context c,String subject) {
        JsonArray result=new JsonArray();
        synchronized(DatabaseWriteLock.class) {
            owner(c);
            try(Cursor rows=DatabaseHelper.getInstance(c).getReadableDatabase().rawQuery(
                "SELECT event_id,student_id,source_kind,captured_ms FROM local_face_sources s WHERE subject_id=? AND actor_email=? AND NOT EXISTS(SELECT 1 FROM local_face_binding_sources b WHERE b.source_id=s.event_id) ORDER BY captured_ms DESC LIMIT 50",
                new String[]{subject,AccessPolicy.email()})) {
                java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));
                while(rows.moveToNext()) { JsonObject r=new JsonObject();r.addProperty("source_event_id",rows.getString(0));r.addProperty("student_id",rows.getString(1));r.addProperty("source_kind",rows.getString(2));r.addProperty("source_actor",AccessPolicy.email());r.addProperty("captured_at",f.format(new Date(rows.getLong(3))));result.add(r); }
            }
        }
        return result;
    }
    static String bind(Context c,AttendanceSessionRepository repo,AttendanceSessionRepository.Session session,JsonArray records) {
        synchronized(DatabaseWriteLock.class) {
            if(!repo.authorized()||session==null||!repo.reportTargetId().equals(session.subject_id)||!"OPEN".equals(session.state)||records==null||records.size()<1||records.size()>50)throw new SecurityException();
            JsonArray current=available(c,session.subject_id);
            Set<String> sources=new HashSet<>();for(JsonElement r:current)sources.add(r.toString());
            Set<String> students=new HashSet<>();for(JsonElement r:records)if(!sources.contains(r.toString())||!students.add(r.getAsJsonObject().get("student_id").getAsString()))throw new IllegalStateException();
            String id=UUID.randomUUID().toString();JsonObject body=new JsonObject();body.addProperty("event_id",id);body.addProperty("expected_session_version",session.version);body.add("records",records.deepCopy());
            SQLiteDatabase db=DatabaseHelper.getInstance(c).getWritableDatabase();db.beginTransaction();
            try {
                ContentValues v=new ContentValues();v.put("event_id",id);v.put("owner",owner(c));v.put("subject_id",session.subject_id);v.put("session_id",session.session_id);v.put("body",body.toString());db.insertOrThrow("local_face_bindings",null,v);
                for(JsonElement r:records) {ContentValues b=new ContentValues();b.put("source_id",r.getAsJsonObject().get("source_event_id").getAsString());b.put("binding_id",id);db.insertOrThrow("local_face_binding_sources",null,b);}
                if(!repo.authorized())throw new SecurityException();db.setTransactionSuccessful();
            } finally {db.endTransaction();}
            return id;
        }
    }
    static void enqueue(Context c) {
        androidx.work.WorkManager.getInstance(c).enqueueUniqueWork("local-face-bound-import",androidx.work.ExistingWorkPolicy.KEEP,
            new androidx.work.OneTimeWorkRequest.Builder(LocalAttendanceImportWorker.class)
            .setConstraints(new androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL,30,java.util.concurrent.TimeUnit.SECONDS).build());
    }
    public static void enqueueIfPending(Context c) {
        try {
            String key=owner(c);boolean found;
            synchronized(DatabaseWriteLock.class){try(Cursor r=DatabaseHelper.getInstance(c).getReadableDatabase().rawQuery("SELECT 1 FROM local_face_bindings WHERE owner=? AND state='PENDING' LIMIT 1",new String[]{key})){found=r.moveToFirst();}}
            if(found)enqueue(c);
        }catch(RuntimeException ignored){/* Ended/scoped-out sessions cannot upload. */}
    }
    static void route(Context c,AttendanceSessionRepository repo,AttendanceSessionRepository.Session session,boolean enabled) {
        synchronized(DatabaseWriteLock.class) {
            if(!repo.authorized()||session==null||!repo.reportTargetId().equals(session.subject_id)||!"OPEN".equals(session.state))throw new SecurityException();
            parse(session.starts_at);parse(session.ends_at);parse(session.opened_at);
            ContentValues value=new ContentValues();value.put("route_id",UUID.randomUUID().toString());value.put("actor_email",AccessPolicy.email());value.put("subject_id",session.subject_id);
            value.put("owner",owner(c));value.put("server",new AndroidSyncPrefs(c).getServerUrl());value.put("session_json",new Gson().toJson(session));value.put("enabled",enabled?1:0);
            var db=DatabaseHelper.getInstance(c).getWritableDatabase();
            long created=System.currentTimeMillis();try(Cursor last=db.rawQuery("SELECT MAX(created_ms) FROM local_face_routes WHERE actor_email=? AND subject_id=?",new String[]{AccessPolicy.email(),session.subject_id})){if(last.moveToFirst()&&!last.isNull(0))created=Math.max(created,last.getLong(0)+1);}
            value.put("created_ms",created);db.insertOrThrow("local_face_routes",null,value);
        }
    }
    private static long parse(String instant) {
        if(instant==null)throw new IllegalArgumentException();
        try {
            java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));f.setLenient(false);
            java.text.ParsePosition position=new java.text.ParsePosition(0);Date value=f.parse(instant,position);if(value==null||position.getIndex()!=instant.length())throw new IllegalArgumentException();return value.getTime();
        }catch(RuntimeException e){throw new IllegalArgumentException("Invalid session time");}
    }
    private static void bindFuture(Context c,SQLiteDatabase db,ContentValues source) {
        try(Cursor row=db.rawQuery("SELECT owner,server,session_json,enabled FROM local_face_routes WHERE actor_email=? AND subject_id=? ORDER BY created_ms DESC LIMIT 1",new String[]{source.getAsString("actor_email"),source.getAsString("subject_id")})) {
            if(!row.moveToFirst()||row.getInt(3)!=1||!Objects.equals(row.getString(1),new AndroidSyncPrefs(c).getServerUrl()))return;
            AttendanceSessionRepository.Session session=new Gson().fromJson(row.getString(2),AttendanceSessionRepository.Session.class);
            long now=source.getAsLong("captured_ms"),start=parse(session.starts_at),end=parse(session.ends_at),opened=parse(session.opened_at);
            if(!source.getAsString("subject_id").equals(session.subject_id)||now<opened||!(now>=start&&now<=start+15*60_000L||now>end&&now<=end+15*60_000L))return;
            java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));
            JsonObject record=new JsonObject();record.addProperty("source_event_id",source.getAsString("event_id"));record.addProperty("student_id",source.getAsString("student_id"));record.addProperty("source_actor",source.getAsString("actor_email"));record.addProperty("source_kind",source.getAsString("source_kind"));record.addProperty("captured_at",f.format(new Date(now)));
            JsonArray records=new JsonArray();records.add(record);String id=UUID.randomUUID().toString();JsonObject body=new JsonObject();body.addProperty("event_id",id);body.addProperty("expected_session_version",session.version);body.add("records",records);
            ContentValues binding=new ContentValues();binding.put("event_id",id);binding.put("owner",row.getString(0));binding.put("subject_id",session.subject_id);binding.put("session_id",session.session_id);binding.put("body",body.toString());db.insertOrThrow("local_face_bindings",null,binding);
            ContentValues link=new ContentValues();link.put("source_id",source.getAsString("event_id"));link.put("binding_id",id);db.insertOrThrow("local_face_binding_sources",null,link);
        }
    }
    interface RepositoryFactory { AttendanceSessionRepository create(String subject); }
    public static boolean drain(Context c) {
        return drain(c,subject->new AttendanceSessionRepository(c,subject,AttendanceSessionRepository.identity(c)));
    }
    static boolean drain(Context c,RepositoryFactory factory) {
        final String expected;try{expected=owner(c);}catch(SecurityException ended){return true;}
        List<String[]> jobs=new ArrayList<>();synchronized(DatabaseWriteLock.class){
            try(Cursor r=DatabaseHelper.getInstance(c).getReadableDatabase().rawQuery("SELECT event_id,subject_id,session_id,body FROM local_face_bindings WHERE owner=? AND state='PENDING' ORDER BY event_id LIMIT 20",new String[]{expected})) {while(r.moveToNext())jobs.add(new String[]{r.getString(0),r.getString(1),r.getString(2),r.getString(3)});}
        }
        for(String[] job:jobs) {
            try {
                if(!expected.equals(owner(c)))return true;
                AttendanceSessionRepository repo=factory.create(job[1]);
                retrofit2.Response<JsonObject> capability=repo.collaboration().capabilities().execute();JsonObject contract=capability.body();
                if(!capability.isSuccessful()||contract==null||!contract.has("contract")||!"IRIAEGIS_SYNC_REVISION_V1".equals(contract.get("contract").getAsString())||!contract.has("enabled")||!contract.get("enabled").getAsBoolean())return false;
                retrofit2.Response<JsonObject> response=repo.collaboration().imports(job[1],job[2],new JsonParser().parse(job[3]).getAsJsonObject()).execute();
                synchronized(DatabaseWriteLock.class) {
                    if(!expected.equals(owner(c))||!repo.authorized())return true;
                    String state;
                    if(response.isSuccessful()&&response.body()!=null) {
                        JsonObject body=response.body(),sent=new JsonParser().parse(job[3]).getAsJsonObject();
                        Set<String> wanted=new HashSet<>(),actual=new HashSet<>();for(JsonElement r:sent.getAsJsonArray("records"))wanted.add(r.getAsJsonObject().get("source_event_id").getAsString());
                        for(JsonElement r:body.getAsJsonArray("source_event_ids"))actual.add(r.getAsString());
                        if(!job[0].equals(body.get("event_id").getAsString())||!job[2].equals(body.get("session_id").getAsString())||!wanted.equals(actual)||body.getAsJsonArray("source_event_ids").size()!=wanted.size())return false;
                        state="SYNCED";
                    } else if(response.code()==409||response.code()==403||response.code()==422||response.code()==404)state="REVIEW";
                    else return false;
                    DatabaseHelper.getInstance(c).getWritableDatabase().execSQL("UPDATE local_face_bindings SET state=? WHERE event_id=? AND owner=?",new Object[]{state,job[0],expected});
                }
            }catch(java.io.IOException|RuntimeException failure){return false;}
        }
        return jobs.size()<20;
    }
}
