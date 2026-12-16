package com.iritech.irissample;

import android.content.*;
import android.net.*;
import android.os.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.iritech.irissample.sync.manager.SyncManager;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public class SyncCenterActivity extends AppCompatActivity {
    private SyncCenterRepository repository;
    private LinearLayout rows;
    private TextView message;
    private Button sync;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean active,loading,requesting; private int epoch;
    private java.util.UUID requested;
    private String rendered;
    private final Runnable tick=new Runnable(){public void run(){refresh();if(active)handler.postDelayed(this,2_000);}};
    static Intent intent(Context c){return new Intent(c,SyncCenterActivity.class).putExtra("identity",ExistingStudentEnrollmentRepository.identity(c));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        Bundle identity=getIntent().getBundleExtra("identity");if(identity==null){finish();return;}
        repository=new SyncCenterRepository(this,identity);if(!repository.authorized()){finish();return;}
        LinearLayout content = QuickPanel.open(this, R.string.quick_sync, R.drawable.ic_home_sync);
        QuickPanel.line(content, getString(R.string.sync_center_notice));
        message=FeatureUi.text(content,"");FeatureUi.status(message);
        sync=FeatureUi.button(content,getString(R.string.sync_center_now));sync.setEnabled(false);
        sync.setOnClickListener(v->{if(!repository.authorized()||!sync.isEnabled())return;sync.setEnabled(false);
            requesting=true;
            worker.execute(()->{java.util.UUID result=null;try{result=repository.sync();}catch(RuntimeException ignored){}
                java.util.UUID id=result;handler.post(()->{requesting=false;if(isDestroyed()||!repository.authorized())return;
                    if(id==null){message.setText(R.string.sync_center_error);return;}
                    requested=id;message.setText(R.string.sync_center_queued);
                    androidx.lifecycle.LiveData<androidx.work.WorkInfo> work=androidx.work.WorkManager.getInstance(this).getWorkInfoByIdLiveData(id);
                    work.observe(this,info->{if(info!=null&&info.getState().isFinished()){requested=null;rendered=null;work.removeObservers(this);}if(active&&repository.authorized())refresh();});
                });});
        });
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);content.addView(rows);
    }
    private boolean connected(){ConnectivityManager m=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        android.net.NetworkInfo n=m==null?null:m.getActiveNetworkInfo();return n!=null&&n.isConnected();}
    private void refresh(){if(!active||loading)return;loading=true;int run=epoch;
        worker.execute(()->{SyncCenterRepository.Snapshot snapshot=null;try{snapshot=repository.load();}catch(RuntimeException ignored){}
            SyncCenterRepository.Snapshot ready=snapshot;handler.post(()->{loading=false;if(!active||run!=epoch)return;
                if(!repository.authorized()){finish();return;}if(ready==null){rows.removeAllViews();sync.setEnabled(false);message.setText(R.string.sync_center_error);return;}
                sync.setEnabled(ready.online&&requested==null&&!requesting);
                SyncManager manager=SyncManager.getInstanceOrNull();boolean running=manager!=null&&manager.isSyncingNow();
                StringBuilder fingerprint=new StringBuilder(ready.online+":"+ready.pending+":"+ready.failed+":"+ready.deferred+":"+connected()+":"+running+":"+ready.history);
                for(SyncCenterRepository.Review row:ready.reviews)fingerprint.append(row.student).append(row.subject).append(row.label);
                String stamp=fingerprint.toString();if(stamp.equals(rendered))return;rendered=stamp;rows.removeAllViews();
                if(!ready.online){QuickPanel.line(rows,getString(R.string.quick_local));return;}
                FeatureUi.text(rows,getString(connected()?R.string.sync_center_online:R.string.sync_center_offline));
                FeatureUi.text(rows,getString(R.string.sync_center_counts,ready.pending,ready.failed,ready.deferred));
                FeatureUi.text(rows,getString(running?R.string.sync_center_running:R.string.sync_center_idle));
                FeatureUi.heading(FeatureUi.text(rows,getString(R.string.sync_center_history)));
                if(ready.history.length()==0)FeatureUi.text(rows,getString(R.string.sync_center_no_history));
                for(int i=0;i<ready.history.length()&&i<10;i++)try{JSONObject h=ready.history.getJSONObject(i);
                    SimpleDateFormat f=new SimpleDateFormat("dd/MM HH:mm:ss",Locale.getDefault());
                    FeatureUi.text(rows,getString(R.string.sync_center_history_row,f.format(new Date(h.getLong("at"))),getString(SyncCenterHistory.label(h.getString("type"))),h.getInt("pushed"),h.getInt("pulled"),h.getInt("failed")));
                }catch(JSONException ignored){}
                if (getResources().getBoolean(R.bool.show_session_tools)) {
                    FeatureUi.heading(FeatureUi.text(rows,getString(R.string.sync_center_conflicts)));FeatureUi.text(rows,getString(R.string.sync_center_conflict_notice));
                    if(ready.reviews.isEmpty())FeatureUi.text(rows,getString(R.string.sync_center_review_empty));
                    for(SyncCenterRepository.Review row:ready.reviews){Button review=FeatureUi.button(rows,getString(R.string.sync_center_review,row.label));
                        review.setOnClickListener(v->{if(!repository.authorized())return;int navigationEpoch=epoch;
                            worker.execute(()->{Intent target=null;try{target=repository.review(row);}catch(RuntimeException ignored){}
                                Intent accepted=target;handler.post(()->{if(active&&navigationEpoch==epoch&&repository.authorized()&&accepted!=null)startActivity(accepted);});});});}
                }
            });});
    }
    @Override protected void onResume(){super.onResume();if(repository==null||!repository.authorized()){finish();return;}active=true;epoch++;rendered=null;handler.post(tick);
        worker.execute(()->{try{repository.autoSync();}catch(RuntimeException ignored){}});}
    @Override protected void onPause(){active=false;loading=false;epoch++;handler.removeCallbacks(tick);if(rows!=null)rows.removeAllViews();super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);worker.shutdownNow();super.onDestroy();}
}
