package com.iritech.irissample;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import java.util.concurrent.ConcurrentHashMap;

/** Foreground-owned sampler. No persistence, WiFi scans, network requests or background service. */
final class AttendanceContextSignals implements AutoCloseable,LocationListener {
    private final Context context;
    private final ConcurrentHashMap<Network,Wifi> networks=new ConcurrentHashMap<>();
    private ConnectivityManager connectivity;private ConnectivityManager.NetworkCallback callback;
    private LocationManager locations;private volatile boolean active;private volatile int generation;
    private static final class Wifi { final String bssid;final int rssi;final long at;
        Wifi(WifiInfo info){bssid=info.getBSSID();rssi=info.getRssi();at=SystemClock.elapsedRealtime();} }
    AttendanceContextSignals(Context c){context=c.getApplicationContext();}
    boolean permitted(){return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    void start(){
        if(active)return;active=true;generation++;
        if(!permitted()){active=false;return;}
        locations=(LocationManager)context.getSystemService(Context.LOCATION_SERVICE);
        if(locations!=null)for(String p:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}){
            try{if(locations.isProviderEnabled(p))locations.requestLocationUpdates(p,2000,0,this,Looper.getMainLooper());}catch(SecurityException|IllegalArgumentException ignored){}
        }
        if(Build.VERSION.SDK_INT>=31)startWifi31();
    }
    @androidx.annotation.RequiresApi(31) private void startWifi31(){
        connectivity=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if(connectivity==null)return;
        final int request=generation;
        callback=new ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO){
            @Override public void onCapabilitiesChanged(Network network,NetworkCapabilities caps){
                if(!active||request!=generation||!permitted())return;
                if(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&caps.getTransportInfo() instanceof WifiInfo){
                    Wifi wifi=new Wifi((WifiInfo)caps.getTransportInfo());
                    if(AttendanceContextPolicy.validBssid(wifi.bssid))networks.put(network,wifi);else networks.remove(network);
                }else networks.remove(network);
            }
            @Override public void onLost(Network network){if(request==generation)networks.remove(network);}
        };
        try{connectivity.registerNetworkCallback(new NetworkRequest.Builder().clearCapabilities().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),callback);}
        catch(SecurityException|IllegalArgumentException error){callback=null;networks.clear();}
    }
    @SuppressWarnings("deprecation") AttendanceContextPolicy.Evidence sample(AttendanceContextPolicy.Policy policy){
        AttendanceContextPolicy.Evidence e=new AttendanceContextPolicy.Evidence();
        if(policy!=null&&policy.mode==AttendanceContextPolicy.Mode.OFF)return e;
        Location fix=AttendanceContextGuard.latestLocation(context);
        if(fix!=null){e.lat=fix.getLatitude();e.lon=fix.getLongitude();e.accuracy=fix.hasAccuracy()?(double)fix.getAccuracy():null;
            e.age_ms=(SystemClock.elapsedRealtimeNanos()-fix.getElapsedRealtimeNanos())/1000000;
            e.mock=Build.VERSION.SDK_INT>=31?fix.isMock():fix.isFromMockProvider();}
        if(!permitted())return e;
        Wifi selected=null;
        if(Build.VERSION.SDK_INT>=31){
            for(Wifi candidate:networks.values()){
                if(SystemClock.elapsedRealtime()-candidate.at>30000)continue;
                boolean allowed=matches(policy,candidate.bssid);
                boolean previous=selected!=null&&matches(policy,selected.bssid);
                if(selected==null||allowed&&!previous||allowed==previous&&candidate.rssi>selected.rssi)selected=candidate;
            }
        }else try{
            WifiManager manager=(WifiManager)context.getSystemService(Context.WIFI_SERVICE);
            WifiInfo info=manager==null?null:manager.getConnectionInfo();
            if(info!=null&&AttendanceContextPolicy.validBssid(info.getBSSID()))selected=new Wifi(info);
        }catch(SecurityException ignored){}
        if(selected!=null){e.bssid=selected.bssid;e.rssi=selected.rssi;e.wifi_age_ms=SystemClock.elapsedRealtime()-selected.at;}
        return e;
    }
    private boolean matches(AttendanceContextPolicy.Policy p,String bssid){if(p!=null&&p.bssids!=null)for(String b:p.bssids)if(b.equalsIgnoreCase(bssid))return true;return false;}
    void refresh(){if(active){close();start();}}
    @Override public void close(){active=false;generation++;networks.clear();
        if(connectivity!=null&&callback!=null)try{connectivity.unregisterNetworkCallback(callback);}catch(IllegalArgumentException|SecurityException ignored){}
        callback=null;if(locations!=null)try{locations.removeUpdates(this);}catch(SecurityException ignored){}locations=null;
    }
    @Override public void onLocationChanged(Location l){}
    @Override public void onProviderEnabled(String p){}
    @Override public void onProviderDisabled(String p){}
    @Override public void onStatusChanged(String p,int s,Bundle extras){}
}
