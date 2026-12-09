package com.iritech.irissample;

import android.content.Intent;
import android.os.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Shared dashboard/full schedule projection. All DB work is off the UI thread. */
final class SchedulePanel {
    interface Navigator { void open(Intent intent); }
    private final LinearLayout parent;
    private final SmartScheduleRepository repository;
    private final Navigator navigate;
    private final boolean full;
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private boolean active,loading,navigating;
    private int epoch;
    private final Runnable tick=new Runnable(){@Override public void run(){refresh();if(active)handler.postDelayed(this,30_000);}};
    SchedulePanel(LinearLayout parent,boolean full,Navigator navigate) {
        this.parent=parent;this.full=full;this.navigate=navigate;
        repository=new SmartScheduleRepository(parent.getContext(),ExistingStudentEnrollmentRepository.identity(parent.getContext()));
    }
    void start(){if(active)return;active=true;epoch++;handler.post(tick);}
    void stop(){active=false;loading=false;navigating=false;epoch++;handler.removeCallbacksAndMessages(null);parent.removeAllViews();}
    void close(){stop();executor.shutdownNow();}
    void refresh(){
        if(!active||loading)return;loading=true;int run=epoch;
        executor.execute(()->{
            List<SmartSchedulePlanner.Occurrence> rows=null;
            try{rows=repository.panel(System.currentTimeMillis(),full);}catch(RuntimeException ignored){}
            List<SmartSchedulePlanner.Occurrence> ready=rows;
            handler.post(()->{loading=false;if(!active||run!=epoch)return;
                parent.removeAllViews();if(!repository.authorized())return;
                if(ready==null){FeatureUi.text(parent,parent.getContext().getString(R.string.schedule_error));return;}
                long now=System.currentTimeMillis();int shown=0;
                for(SmartSchedulePlanner.Occurrence row:ready){
                    if(!full&&!row.ongoing(now)&&row.start-now>60*SmartSchedulePlanner.MINUTE)continue;
                    SimpleDateFormat f=new SimpleDateFormat("EEE dd/MM HH:mm",new Locale("vi","VN"));f.setTimeZone(SmartSchedulePlanner.ZONE);
                    String time=f.format(new Date(row.start));
                    Button button=FeatureUi.button(parent,parent.getContext().getString(row.end<=now?R.string.schedule_ended:row.ongoing(now)?R.string.schedule_current:R.string.schedule_upcoming,row.course.name,time));
                    button.setOnClickListener(v->{if(navigating||!repository.authorized())return;navigating=true;int navigationEpoch=epoch;
                        // Re-read at tap time: assignment/semester/timetable may have changed since rendering.
                        executor.execute(()->{boolean valid=false;
                            try{for(SmartSchedulePlanner.Occurrence latest:repository.panel(System.currentTimeMillis(),full))if(latest.key().equals(row.key()))valid=true;}catch(RuntimeException ignored){}
                            boolean accepted=valid;handler.post(()->{if(navigationEpoch!=epoch)return;if(active&&accepted&&repository.authorized())
                                try{navigate.open(SmartScheduleRepository.destination(parent.getContext(),row.course.id));}catch(SecurityException ignored){navigating=false;}
                                else navigating=false;});
                        });
                    });
                    shown++;if(!full&&shown==3)break;
                }
                if(shown==0)FeatureUi.text(parent,parent.getContext().getString(full?R.string.schedule_empty:R.string.schedule_none_now));
            });
        });
    }
}
