package com.iritech.irissample;

import android.Manifest;
import android.app.Application;
import android.net.*;
import android.net.wifi.WifiInfo;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Framework shadow only; no Wi-Fi/location hardware or emulator. */
@RunWith(org.robolectric.RobolectricTestRunner.class) @Config(sdk=34,application=Application.class)
public class AttendanceContextSignalsRobolectricTest {
    Application app;AttendanceContextSignals source;ConnectivityManager cm;
    @Before public void setup(){app=RuntimeEnvironment.getApplication();Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION);
        cm=(ConnectivityManager)app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);source=new AttendanceContextSignals(app);}
    @After public void cleanup(){source.close();}
    AttendanceContextPolicy.Policy policy(){var p=new AttendanceContextPolicy.Policy();p.mode=AttendanceContextPolicy.Mode.WIFI;p.bssids=Collections.singletonList("12:34:56:78:9a:bc");p.min_rssi=-70;return p;}
    ConnectivityManager.NetworkCallback callback(){return Shadows.shadowOf(cm).getNetworkCallbacks().iterator().next();}
    NetworkCapabilities caps(String bssid,int rssi){NetworkCapabilities caps=org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
        Shadows.shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        Shadows.shadowOf(caps).setTransportInfo(new WifiInfo.Builder().setBssid(bssid).setRssi(rssi).build());return caps;}
    @Test public void modernCallbackReadsWifiAndLossOrRedactionClearsEvidence(){
        assertNull(source.sample(policy()).bssid);source.start();var c=callback();Network network=org.robolectric.shadows.ShadowNetwork.newInstance(100);
        c.onCapabilitiesChanged(network,caps("12:34:56:78:9a:bc",-60));
        assertEquals(AttendanceContextPolicy.Reason.PASS,AttendanceContextPolicy.assess(policy(),source.sample(policy())).reason);
        c.onCapabilitiesChanged(network,caps("02:00:00:00:00:00",-60));assertNull(source.sample(policy()).bssid);
        c.onCapabilitiesChanged(network,caps("12:34:56:78:9a:bc",-60));c.onLost(network);assertNull(source.sample(policy()).bssid);
    }
    @Test public void closedSamplerAndPriorCallbackCannotSupplyFreshEvidenceAfterResume(){
        source.start();var old=callback();Network network=org.robolectric.shadows.ShadowNetwork.newInstance(100);source.close();source.start();var current=callback();
        old.onCapabilitiesChanged(network,caps("12:34:56:78:9a:bc",-60));assertNull(source.sample(policy()).bssid);
        current.onCapabilitiesChanged(network,caps("12:34:56:78:9a:bc",-60));old.onLost(network);assertNotNull(source.sample(policy()).bssid);
        source.close();assertTrue(Shadows.shadowOf(cm).getNetworkCallbacks().isEmpty());assertNull(source.sample(policy()).bssid);
    }
    @Test public void offSendsNoLocationOrWifiAndRevokedPermissionCannotUseCache(){
        source.start();callback().onCapabilitiesChanged(org.robolectric.shadows.ShadowNetwork.newInstance(100),caps("12:34:56:78:9a:bc",-60));
        var off=new AttendanceContextPolicy.Policy();off.mode=AttendanceContextPolicy.Mode.OFF;
        var e=source.sample(off);assertNull(e.lat);assertNull(e.bssid);assertNull(e.rssi);
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION);assertNull(source.sample(policy()).bssid);
    }
    @Test public void missingRemoteFieldsDoNotInheritLocalOffDefaults(){
        var gson=new com.google.gson.Gson();
        assertFalse(gson.fromJson("{\"mode\":\"OFF\"}",AttendanceContextPolicy.RemotePolicy.class).valid());
        assertFalse(gson.fromJson("{\"contract\":\"IRIAEGIS_CONTEXT_V1\",\"mode\":\"OFF\",\"bssids\":[]}",AttendanceContextPolicy.RemotePolicy.class).valid());
    }
}
