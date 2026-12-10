package com.iritech.irissample;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

final class AttendanceContextGuard {
    private static final java.util.Map<SharedPreferences,AttendanceContextSignals> sources=new java.util.WeakHashMap<>();
    /** Owned by a visible Activity; never requests permissions or runs in the background. */
    static final class Monitor {
        private final AttendanceContextSignals source;private final SharedPreferences prefs;
        Monitor(Context context,String subject){
            prefs=preferences(context,subject);source=new AttendanceContextSignals(context);
            synchronized(sources){sources.put(prefs,source);}
            if(mode(prefs)!=AttendanceContextPolicy.Mode.OFF)source.start();
        }
        public void close(){source.close();synchronized(sources){if(sources.get(prefs)==source)sources.remove(prefs);}}
    }
    @SuppressWarnings("deprecation") static Location latestLocation(Context context){
        if(context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)return null;
        LocationManager manager=(LocationManager)context.getSystemService(Context.LOCATION_SERVICE);if(manager==null)return null;
        Location best=null;
        try{for(String provider:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}){
            if(!manager.isProviderEnabled(provider))continue;Location fix=manager.getLastKnownLocation(provider);
            if(fix!=null&&(best==null||fix.getElapsedRealtimeNanos()>best.getElapsedRealtimeNanos()))best=fix;
        }}catch(SecurityException|IllegalArgumentException ignored){return null;}return best;
    }
    static AttendanceContextPolicy.Policy policy(SharedPreferences p){
        AttendanceContextPolicy.Policy config=new AttendanceContextPolicy.Policy();config.mode=mode(p);
        config.lat=number(p,"lat");config.lon=number(p,"lon");config.radius_m=number(p,"radius");
        String raw=p.getString("bssids",p.getString("bssid",""));
        if(raw!=null&&!raw.trim().isEmpty())for(String value:raw.trim().split("[\\s,;]+"))config.bssids.add(value);
        String rssi=p.getString("min_rssi","");try{config.min_rssi=rssi==null||rssi.trim().isEmpty()?null:Integer.valueOf(rssi.trim());}
        catch(NumberFormatException error){config.min_rssi=1;}return config;
    }
    static AttendanceContextPolicy.Result details(Context context,String subject){
        SharedPreferences prefs=preferences(context,subject);AttendanceContextPolicy.Policy p=policy(prefs);AttendanceContextSignals source;
        synchronized(sources){source=sources.get(prefs);}
        if(source==null)source=new AttendanceContextSignals(context);
        return AttendanceContextPolicy.assess(p,source.sample(p));
    }
    static String explanation(Context c,AttendanceContextPolicy.Result result){return c.getResources().getStringArray(R.array.context_reasons)[result.reason.ordinal()];}
    static SharedPreferences preferences(Context context, String subject) {
        try {
            AndroidSyncPrefs sync = new AndroidSyncPrefs(context);
            String scope = AccessPolicy.email() + "\n" + sync.getServerUrl() + "\n"
                    + sync.getServerAccountId() + "\n" + sync.isServerMode() + "\n" + subject;
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(scope.getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte value : digest) key.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            return context.getSharedPreferences("attendance_context_" + key, Context.MODE_PRIVATE);
        } catch (java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }

    static AttendanceContextPolicy.Mode mode(SharedPreferences prefs) {
        try { return AttendanceContextPolicy.Mode.valueOf(prefs.getString("mode", "OFF")); }
        catch (IllegalArgumentException error) { return null; }
    }

    static Location freshLocation(Context context) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            return null;
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) return null;
        Location best = null;
        try {
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (!manager.isProviderEnabled(provider)) continue;
                Location fix = manager.getLastKnownLocation(provider);
                if (fix == null || !fix.hasAccuracy() || fix.isFromMockProvider()) continue;
                long age = (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1000000;
                if (age < 0 || age > 30000 || fix.getAccuracy() <= 0 || fix.getAccuracy() > 100) continue;
                if (best == null || fix.getAccuracy() < best.getAccuracy()) best = fix;
            }
        } catch (SecurityException | IllegalArgumentException ignored) { return null; }
        return best;
    }

    @SuppressWarnings("deprecation")
    static String bssid(Context context) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            return null;
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wifi == null ? null : wifi.getConnectionInfo();
            String value = info == null ? null : info.getBSSID();
            return AttendanceContextPolicy.validBssid(value) ? value : null;
        } catch (SecurityException ignored) { return null; }
    }

    static AttendanceContextPolicy.Verdict check(Context context, String subject) {
        return details(context,subject).verdict;
    }

    static double number(SharedPreferences prefs, String key) {
        try { return Double.parseDouble(prefs.getString(key, "NaN")); }
        catch (NumberFormatException error) { return Double.NaN; }
    }

    static boolean require(android.app.Activity activity, String subject) {
        AttendanceContextPolicy.Result result=details(activity,subject);
        if (result.verdict == AttendanceContextPolicy.Verdict.PASS) return true;
        android.widget.Toast.makeText(activity, explanation(activity,result), android.widget.Toast.LENGTH_LONG).show();
        return false;
    }
}
