package com.iritech.irissample;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AttendanceContextMeshTest {
    AttendanceContextPolicy.Policy policy(AttendanceContextPolicy.Mode mode){
        var p=new AttendanceContextPolicy.Policy();p.mode=mode;p.lat=10.;p.lon=106.;p.radius_m=100.;p.min_rssi=-70;
        p.bssids=Arrays.asList("12:34:56:78:9a:bc","12:34:56:78:9a:bd");return p;
    }
    AttendanceContextPolicy.Evidence signals(){var e=new AttendanceContextPolicy.Evidence();e.lat=10.;e.lon=106.;e.accuracy=5.;e.age_ms=0L;e.mock=false;
        e.bssid="12:34:56:78:9A:BD";e.rssi=-60;e.wifi_age_ms=0L;return e;}
    @Test public void bothAcceptsAnyMeshNodeCaseInsensitivelyAndRejectsWeakOrStaleWifi(){
        var p=policy(AttendanceContextPolicy.Mode.BOTH);var e=signals();assertEquals(AttendanceContextPolicy.Reason.PASS,AttendanceContextPolicy.assess(p,e).reason);
        e.rssi=-80;assertEquals(AttendanceContextPolicy.Reason.WIFI_WEAK,AttendanceContextPolicy.assess(p,e).reason);
        e.rssi=-60;e.wifi_age_ms=30001L;assertEquals(AttendanceContextPolicy.Reason.WIFI_STALE,AttendanceContextPolicy.assess(p,e).reason);
    }
    @Test public void anyAllowsOneValidSignalButNeverMockBypass(){
        var p=policy(AttendanceContextPolicy.Mode.ANY);var e=signals();e.lat=11.;
        assertEquals(AttendanceContextPolicy.Reason.PASS,AttendanceContextPolicy.assess(p,e).reason);
        e.mock=true;assertEquals(AttendanceContextPolicy.Reason.MOCK_LOCATION,AttendanceContextPolicy.assess(p,e).reason);
        e.mock=false;e.lat=10.;e.bssid=null;assertEquals(AttendanceContextPolicy.Reason.PASS,AttendanceContextPolicy.assess(p,e).reason);
    }
    @Test public void gpsUncertaintyStalenessAndMissingPermissionCannotPass(){
        var p=policy(AttendanceContextPolicy.Mode.GPS);var e=signals();e.accuracy=101.;
        assertEquals(AttendanceContextPolicy.Reason.LOCATION_INACCURATE,AttendanceContextPolicy.assess(p,e).reason);
        e.accuracy=5.;e.age_ms=30001L;assertEquals(AttendanceContextPolicy.Reason.LOCATION_STALE,AttendanceContextPolicy.assess(p,e).reason);
        e.age_ms=0L;e.lat=11.;assertEquals(AttendanceContextPolicy.Reason.OUTSIDE_RADIUS,AttendanceContextPolicy.assess(p,e).reason);
        assertEquals(AttendanceContextPolicy.Reason.LOCATION_MISSING,AttendanceContextPolicy.assess(p,new AttendanceContextPolicy.Evidence()).reason);
    }
    @Test public void malformedOrMissingRemotePolicyAlwaysFailsClosed(){
        var p=policy(AttendanceContextPolicy.Mode.ANY);p.bssids=Arrays.asList("12:34:56:78:9a:bc","12:34:56:78:9A:BC");assertFalse(p.valid());
        p=policy(AttendanceContextPolicy.Mode.WIFI);p.min_rssi=0;assertFalse(p.valid());
        assertEquals(AttendanceContextPolicy.Reason.INVALID_POLICY,AttendanceContextPolicy.assess(null,signals()).reason);
    }
}
