package com.iritech.irissample;

import android.content.Context;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.model.SyncResult;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Bounded device-private result metadata. Never stores messages, payloads or credentials. */
public final class SyncCenterHistory {
    private static final String PREFS="sync_center_history";
    public static final class Ticket {
        final String key; final long generation,start;
        Ticket(String key,long generation,long start){this.key=key;this.generation=generation;this.start=start;}
    }
    static String key(Context c) {
        AndroidSyncPrefs p=new AndroidSyncPrefs(c);
        if(!p.isServerMode()||p.getServerAccountId()==null||p.getServerAccountId().isEmpty()||p.isAccountTransitionPending())return null;
        try{
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest((p.getServerUrl()+"\n"+p.getServerAccountId()+"\n"+p.getScopeSignature()).getBytes(StandardCharsets.UTF_8));
            StringBuilder b=new StringBuilder();for(byte v:bytes)b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    public static Ticket begin(Context c){try{return new Ticket(key(c),new AndroidSyncPrefs(c).getSessionGeneration(),System.currentTimeMillis());}catch(RuntimeException ignored){return null;}}
    public static synchronized void finish(Context c,Ticket ticket,SyncResult result){
        try{
            if(ticket==null||ticket.key==null||result==null||!ticket.key.equals(key(c))||ticket.generation!=new AndroidSyncPrefs(c).getSessionGeneration())return;
            JSONArray old=read(c,ticket.key),next=new JSONArray();
            JSONObject row=new JSONObject();row.put("at",System.currentTimeMillis());row.put("duration",Math.max(0,System.currentTimeMillis()-ticket.start));
            row.put("type",result.getErrorType().name());row.put("pushed",result.getPushedCount());row.put("pulled",result.getPulledCount());row.put("failed",result.getFailedCount());next.put(row);
            for(int i=0;i<old.length()&&i<29;i++)next.put(old.getJSONObject(i));
            c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(ticket.key,next.toString()).apply();
        }catch(RuntimeException|JSONException ignored){/* Telemetry must never change the sync outcome. */}
    }
    static synchronized JSONArray read(Context c,String key){
        if(key==null)return new JSONArray();
        try{return new JSONArray(c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(key,"[]"));}
        catch(JSONException ignored){return new JSONArray();}
    }
    static int label(String code){
        if("NONE".equals(code))return R.string.sync_center_result_success;
        if("AUTH_ERROR".equals(code))return R.string.sync_center_result_auth;
        if("VALIDATION_ERROR".equals(code))return R.string.sync_center_result_validation;
        if("NETWORK_ERROR".equals(code)||"SERVER_ERROR".equals(code))return R.string.sync_center_result_network;
        if("MORE_DATA".equals(code))return R.string.sync_center_result_more;
        if(code.startsWith("SKIPPED_"))return R.string.sync_center_result_skip;
        return R.string.sync_center_result_error;
    }
}
