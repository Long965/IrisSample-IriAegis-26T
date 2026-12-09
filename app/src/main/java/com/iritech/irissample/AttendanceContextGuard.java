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
    /** Owned by a visible Activity; never requests permissions or runs in the background. */
    static final class Monitor implements android.location.LocationListener {
        private LocationManager manager;
        Monitor(Context context, String subject) {
            AttendanceContextPolicy.Mode selected = mode(preferences(context, subject));
            if (subject == null || (selected != AttendanceContextPolicy.Mode.GPS && selected != AttendanceContextPolicy.Mode.BOTH)
                    || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
            manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (manager == null) return;
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try { if (manager.isProviderEnabled(provider)) manager.requestLocationUpdates(provider, 2000, 0, this, android.os.Looper.getMainLooper()); }
                catch (SecurityException | IllegalArgumentException ignored) { }
            }
        }
        public void close() {
            if (manager != null) { try { manager.removeUpdates(this); } catch (SecurityException ignored) { } manager = null; }
        }
        @Override public void onLocationChanged(Location location) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) { }
        @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) { }
    }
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
        SharedPreferences prefs = preferences(context, subject);
        AttendanceContextPolicy.Mode mode = mode(prefs);
        if (mode == AttendanceContextPolicy.Mode.OFF) return AttendanceContextPolicy.Verdict.PASS;
        Location fix = freshLocation(context);
        long age = fix == null ? -1 : (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1000000;
        return AttendanceContextPolicy.evaluate(mode, number(prefs, "lat"), number(prefs, "lon"),
                number(prefs, "radius"), prefs.getString("bssid", ""),
                fix == null ? Double.NaN : fix.getLatitude(), fix == null ? Double.NaN : fix.getLongitude(),
                fix == null ? Double.NaN : fix.getAccuracy(), age, fix != null && fix.isFromMockProvider(),
                fix != null, bssid(context));
    }

    static double number(SharedPreferences prefs, String key) {
        try { return Double.parseDouble(prefs.getString(key, "NaN")); }
        catch (NumberFormatException error) { return Double.NaN; }
    }

    static boolean require(android.app.Activity activity, String subject) {
        if (check(activity, subject) == AttendanceContextPolicy.Verdict.PASS) return true;
        android.widget.Toast.makeText(activity, R.string.context_blocked, android.widget.Toast.LENGTH_LONG).show();
        return false;
    }
}
