package com.iritech.irissample;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class AttendanceContextActivity extends AppCompatActivity {
    private String subject;
    private ExistingStudentEnrollmentRepository identity;
    private SharedPreferences prefs;
    private Spinner mode;
    private EditText lat, lon, radius, wifi,rssi;
    private AttendanceContextGuard.Monitor contextMonitor;
    private AttendanceSessionRepository serverRepository;private retrofit2.Call<?> serverPending;private Integer serverVersion;private int serverGeneration;
    private TextView status;
    private LocationManager manager;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final LocationListener listener = new LocationListener() {
        public void onLocationChanged(Location location) { populate(); }
        public void onStatusChanged(String provider, int state, Bundle extras) { }
        public void onProviderEnabled(String provider) { }
        public void onProviderDisabled(String provider) { }
    };

    static Intent intent(android.content.Context context, String subject) {
        return new Intent(context, AttendanceContextActivity.class).putExtra("subject_id", subject)
                .putExtra("identity", ExistingStudentEnrollmentRepository.identity(context));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        subject = getIntent().getStringExtra("subject_id");
        Bundle captured = saved == null ? getIntent().getBundleExtra("identity") : saved.getBundle("identity");
        if (subject == null || subject.isEmpty() || captured == null) { finish(); return; }
        identity = new ExistingStudentEnrollmentRepository(this, subject, captured);
        if (!allowed()) { finish(); return; }
        prefs = AttendanceContextGuard.preferences(this, subject);
        LinearLayout content = FeatureUi.screen(this, getString(R.string.context_title));
        FeatureUi.explain(FeatureUi.text(content, getString(R.string.context_notice)));
        FeatureUi.text(content, subject);
        FeatureUi.label(FeatureUi.text(content, getString(R.string.context_mode)));
        mode = new Spinner(this); FeatureUi.spinner(mode);
        android.widget.ArrayAdapter<CharSequence> adapter = android.widget.ArrayAdapter.createFromResource(
                this, R.array.context_modes, R.layout.item_instructor_selected);
        adapter.setDropDownViewResource(R.layout.item_instructor_dropdown); mode.setAdapter(adapter); content.addView(mode);
        AttendanceContextPolicy.Mode selected = AttendanceContextGuard.mode(prefs);
        mode.setSelection(selected == null ? 0 : selected.ordinal());
        lat = input(content, R.string.context_lat, prefs.getString("lat", ""));
        lon = input(content, R.string.context_lon, prefs.getString("lon", ""));
        radius = input(content, R.string.context_radius, prefs.getString("radius", "100"));
        wifi = input(content, R.string.context_bssid, prefs.getString("bssids",prefs.getString("bssid", "")));
        rssi=input(content,R.string.context_rssi,prefs.getString("min_rssi",""));
        status = FeatureUi.text(content, ""); FeatureUi.status(status);
        if(new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()){
            serverRepository=new AttendanceSessionRepository(this,subject,captured);
            if (getResources().getBoolean(R.bool.show_session_tools)) {
                FeatureUi.text(content,getString(R.string.context_server_notice));
                FeatureUi.button(content,getString(R.string.context_server_load)).setOnClickListener(v->server(false));
                FeatureUi.button(content,getString(R.string.context_server_save)).setOnClickListener(v->server(true));
            }
        }
        FeatureUi.button(content, getString(R.string.context_here)).setOnClickListener(v -> {
            if (!allowed()) { finish(); return; }
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 91);
            } else locate();
        });
        FeatureUi.button(content, getString(R.string.context_save)).setOnClickListener(v -> save());
        FeatureUi.button(content, getString(R.string.context_check)).setOnClickListener(v -> {
            if (!allowed()) { finish(); return; }
            status.setText(AttendanceContextGuard.explanation(this,AttendanceContextGuard.details(this,subject)));
        });
    }

    private EditText input(LinearLayout parent, int title, String value) {
        TextView label = FeatureUi.text(parent, getString(title)); FeatureUi.label(label);
        EditText field = new EditText(this); field.setId(android.view.View.generateViewId());
        field.setSingleLine(true); field.setSaveEnabled(false); field.setText(value);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        FeatureUi.input(field); parent.addView(field); label.setLabelFor(field.getId()); return field;
    }

    private boolean allowed() {
        return identity != null && identity.sameIdentity()
                && AccessPolicy.can(DatabaseHelper.getInstance(this), AccessPolicy.Action.ATTENDANCE, subject);
    }

    private AttendanceContextPolicy.Policy readPolicy(){
        AttendanceContextPolicy.Policy p=new AttendanceContextPolicy.Policy();p.mode=AttendanceContextPolicy.Mode.values()[mode.getSelectedItemPosition()];
        if(p.mode==AttendanceContextPolicy.Mode.GPS||p.mode==AttendanceContextPolicy.Mode.BOTH||p.mode==AttendanceContextPolicy.Mode.ANY){
            p.lat=Double.valueOf(lat.getText().toString().trim());p.lon=Double.valueOf(lon.getText().toString().trim());p.radius_m=Double.valueOf(radius.getText().toString().trim());}
        String bssids=wifi.getText().toString().trim();if(!bssids.isEmpty())for(String b:bssids.split("[\\s,;]+"))p.bssids.add(b);
        String minimum=rssi.getText().toString().trim();p.min_rssi=minimum.isEmpty()?null:Integer.valueOf(minimum);
        if(!p.valid())throw new IllegalArgumentException();return p;
    }
    private void save(){
        if(!allowed()){finish();return;}
        try{AttendanceContextPolicy.Policy p=readPolicy();
            prefs.edit().putString("mode",p.mode.name()).putString("lat",lat.getText().toString().trim())
                .putString("lon",lon.getText().toString().trim()).putString("radius",radius.getText().toString().trim())
                .putString("bssids",wifi.getText().toString().trim()).putString("min_rssi",rssi.getText().toString().trim()).apply();
            if(contextMonitor!=null)contextMonitor.close();contextMonitor=new AttendanceContextGuard.Monitor(this,subject);
            status.setText(R.string.context_saved);
        }catch(IllegalArgumentException error){status.setText(R.string.context_invalid);}
    }
    private void server(boolean save){
        if(!allowed()||serverRepository==null||!serverRepository.authorized()||serverPending!=null)return;
        if(save&&serverVersion==null){status.setText(R.string.context_server_failed);return;}
        try{
            retrofit2.Call<DynamicQrProtocol.ContextResponse> call=save?serverRepository.saveContextPolicy(serverVersion,readPolicy()):serverRepository.contextPolicy();
            serverPending=call;int request=serverGeneration;
            call.enqueue(new retrofit2.Callback<DynamicQrProtocol.ContextResponse>(){
                public void onResponse(retrofit2.Call<DynamicQrProtocol.ContextResponse> c,retrofit2.Response<DynamicQrProtocol.ContextResponse> r){
                    if(r.errorBody()!=null)r.errorBody().close();
                    if(request!=serverGeneration||serverPending!=c||!allowed()||!serverRepository.authorized())return;serverPending=null;
                    DynamicQrProtocol.ContextResponse value=r.body();
                    if(!r.isSuccessful()||value==null||value.version<0||value.configured&&(value.policy==null||!value.policy.valid()||value.policy.version!=value.version)
                            ||!value.configured&&value.version!=0||save&&!value.configured){serverVersion=null;status.setText(R.string.context_server_failed);return;}
                    serverVersion=value.version;
                    if(!save&&value.configured){AttendanceContextPolicy.Policy p=value.policy;mode.setSelection(p.mode.ordinal());
                        lat.setText(p.lat==null?"":p.lat.toString());lon.setText(p.lon==null?"":p.lon.toString());radius.setText(p.radius_m==null?"":p.radius_m.toString());
                        wifi.setText(android.text.TextUtils.join(", ",p.bssids));rssi.setText(p.min_rssi==null?"":p.min_rssi.toString());}
                    status.setText(getString(save?R.string.context_server_saved:R.string.context_server_loaded,value.version));
                }
                public void onFailure(retrofit2.Call<DynamicQrProtocol.ContextResponse> c,Throwable t){if(request==serverGeneration&&serverPending==c&&allowed()){
                    serverPending=null;serverVersion=null;status.setText(R.string.context_server_failed);}}
            });
        }catch(IllegalArgumentException|IllegalStateException error){status.setText(R.string.context_invalid);}
    }

    private void locate() {
        stopLocation();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            status.setText(R.string.context_location_missing); return;
        }
        manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        status.setText(R.string.context_location_missing);
        if (manager == null) return;
        try {
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER})
                if (manager.isProviderEnabled(provider)) manager.requestLocationUpdates(provider, 1000, 0, listener);
            handler.postDelayed(this::stopLocation, 20000);
            populate();
        } catch (SecurityException | IllegalArgumentException ignored) { stopLocation(); }
    }

    private void populate() {
        if (!allowed()) { stopLocation(); finish(); return; }
        Location fix = AttendanceContextGuard.freshLocation(this);
        String bssid = AttendanceContextGuard.bssid(this);
        if (bssid != null) wifi.setText(bssid);
        if (fix != null) {
            lat.setText(Double.toString(fix.getLatitude())); lon.setText(Double.toString(fix.getLongitude()));
            stopLocation();
        }
        status.setText(fix == null ? R.string.context_location_missing : R.string.context_captured);
    }

    private void stopLocation() {
        handler.removeCallbacksAndMessages(null);
        if (manager != null) { try { manager.removeUpdates(listener); } catch (SecurityException ignored) { } }
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == 91 && allowed() && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) locate();
    }
    @Override protected void onResume() { super.onResume(); if (identity != null && !allowed()) finish();else if(prefs!=null)contextMonitor=new AttendanceContextGuard.Monitor(this,subject); }
    @Override protected void onPause() { serverGeneration++;if(serverPending!=null){serverPending.cancel();serverPending=null;serverVersion=null;}stopLocation();if(contextMonitor!=null){contextMonitor.close();contextMonitor=null;} super.onPause(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBundle("identity", getIntent().getBundleExtra("identity")); super.onSaveInstanceState(state);
    }
}
