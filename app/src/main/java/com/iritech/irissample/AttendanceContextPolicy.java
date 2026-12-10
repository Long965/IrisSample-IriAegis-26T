package com.iritech.irissample;

import java.util.Locale;

/** Device-local presence signal, not proof of identity or server-enforced attendance. */
final class AttendanceContextPolicy {
    enum Mode { OFF, GPS, WIFI, BOTH, ANY }
    enum Verdict { PASS, OUTSIDE, UNAVAILABLE }
    static final String CONTRACT="IRIAEGIS_CONTEXT_V1";
    enum Reason { PASS, INVALID_POLICY, MOCK_LOCATION, LOCATION_MISSING, LOCATION_STALE, LOCATION_INACCURATE, OUTSIDE_RADIUS, WIFI_MISSING, WIFI_STALE, WIFI_MISMATCH, WIFI_WEAK }
    static class Policy {
        String contract=CONTRACT;int version=1;Mode mode;
        Double lat,lon,radius_m;java.util.List<String> bssids=new java.util.ArrayList<>();Integer min_rssi;
        boolean valid(){
            if(!CONTRACT.equals(contract)||version<1||mode==null||bssids==null||bssids.size()>32)return false;
            java.util.Set<String> seen=new java.util.HashSet<>();
            for(String b:bssids)if(!validBssid(b)||!seen.add(b.toLowerCase(Locale.ROOT)))return false;
            if(min_rssi!=null&&(min_rssi< -100||min_rssi> -20))return false;
            if(mode==Mode.GPS||mode==Mode.BOTH||mode==Mode.ANY)
                if(lat==null||lon==null||radius_m==null||!coordinates(lat,lon)||!finite(radius_m)||radius_m<10||radius_m>2000)return false;
            return !(mode==Mode.WIFI||mode==Mode.BOTH||mode==Mode.ANY)||!bssids.isEmpty();
        }
    }
    /** Missing wire fields must not inherit local defaults. */
    static final class RemotePolicy extends Policy {
        RemotePolicy(){contract=null;version=0;bssids=null;}
    }
    static final class Evidence {
        Double lat,lon,accuracy;Long age_ms,wifi_age_ms;String bssid;Integer rssi;Boolean mock;
    }
    static final class Result {
        final Verdict verdict;final Reason reason;
        Result(Verdict v,Reason r){verdict=v;reason=r;}
    }
    static Result assess(Policy p,Evidence e){
        if(p==null||!p.valid())return result(Reason.INVALID_POLICY);
        if(p.mode==Mode.OFF)return result(Reason.PASS);
        if(e==null)return result(Reason.LOCATION_MISSING);
        // A mock fix cannot be bypassed by choosing ANY and a matching access point.
        if(Boolean.TRUE.equals(e.mock))return result(Reason.MOCK_LOCATION);
        Result gps=gps(p,e),wifi=wifi(p,e);
        if(p.mode==Mode.GPS)return gps;if(p.mode==Mode.WIFI)return wifi;
        if(p.mode==Mode.ANY){if(gps.verdict==Verdict.PASS||wifi.verdict==Verdict.PASS)return result(Reason.PASS);
            return gps.verdict==Verdict.OUTSIDE?gps:wifi.verdict==Verdict.OUTSIDE?wifi:gps;}
        return gps.verdict!=Verdict.PASS?gps:wifi;
    }
    private static Result gps(Policy p,Evidence e){
        if(e.lat==null||e.lon==null||!coordinates(e.lat,e.lon)||e.accuracy==null||e.mock==null)return result(Reason.LOCATION_MISSING);
        if(e.age_ms==null||e.age_ms<0||e.age_ms>30000)return result(Reason.LOCATION_STALE);
        if(p.lat==null||p.lon==null||p.radius_m==null||!finite(e.accuracy)||e.accuracy<=0||e.accuracy>100||e.accuracy>p.radius_m)return result(Reason.LOCATION_INACCURATE);
        return result(distance(p.lat,p.lon,e.lat,e.lon)+e.accuracy>p.radius_m?Reason.OUTSIDE_RADIUS:Reason.PASS);
    }
    private static Result wifi(Policy p,Evidence e){
        if(!validBssid(e.bssid))return result(Reason.WIFI_MISSING);
        if(e.wifi_age_ms==null||e.wifi_age_ms<0||e.wifi_age_ms>30000)return result(Reason.WIFI_STALE);
        boolean known=false;for(String b:p.bssids)if(b.equalsIgnoreCase(e.bssid)){known=true;break;}
        if(!known)return result(Reason.WIFI_MISMATCH);
        if(p.min_rssi!=null&&(e.rssi==null||e.rssi< -127||e.rssi> -1||e.rssi<p.min_rssi))return result(Reason.WIFI_WEAK);
        return result(Reason.PASS);
    }
    private static Result result(Reason r){return new Result(r==Reason.PASS?Verdict.PASS:
            r==Reason.OUTSIDE_RADIUS||r==Reason.WIFI_MISMATCH||r==Reason.WIFI_WEAK?Verdict.OUTSIDE:Verdict.UNAVAILABLE,r);}
    static double distance(double lat,double lon,double observedLat,double observedLon){
        double p1=Math.toRadians(lat),p2=Math.toRadians(observedLat),dp=p2-p1,dl=Math.toRadians(observedLon-lon);
        double a=Math.sin(dp/2)*Math.sin(dp/2)+Math.cos(p1)*Math.cos(p2)*Math.sin(dl/2)*Math.sin(dl/2);
        return 6371000*2*Math.asin(Math.sqrt(Math.max(0,Math.min(1,a))));
    }

    static boolean validBssid(String value) {
        return value != null && value.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}")
                && !value.equalsIgnoreCase("02:00:00:00:00:00")
                && !value.equalsIgnoreCase("00:00:00:00:00:00")
                && !value.equalsIgnoreCase("ff:ff:ff:ff:ff:ff");
    }

    static Verdict evaluate(Mode mode, double lat, double lon, double radius, String expectedBssid,
                            double observedLat, double observedLon, double accuracy, long ageMs,
                            boolean mock, boolean hasFix, String actualBssid) {
        Policy p=new Policy();p.mode=mode;p.lat=lat;p.lon=lon;p.radius_m=radius;
        if(expectedBssid!=null&&!expectedBssid.isEmpty())p.bssids.add(expectedBssid);
        Evidence e=new Evidence();if(hasFix){e.lat=observedLat;e.lon=observedLon;e.accuracy=accuracy;e.age_ms=ageMs;e.mock=mock;}
        e.bssid=actualBssid;e.wifi_age_ms=0L;return assess(p,e).verdict;
    }

    static boolean coordinates(double lat, double lon) {
        return finite(lat) && finite(lon) && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
    }
    private static boolean finite(double value) { return !Double.isNaN(value) && !Double.isInfinite(value); }
}
