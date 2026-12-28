package com.iritech.irissample;

import android.content.Intent;
import android.os.*;
import android.widget.*;
import android.view.LayoutInflater;
import android.view.View;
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
    private boolean active,loading,navigating,openNext;
    private int epoch;
    private final Runnable tick=new Runnable(){@Override public void run(){refresh();if(active)handler.postDelayed(this,30_000);}};
    SchedulePanel(LinearLayout parent,boolean full,Navigator navigate) {
        this.parent=parent;this.full=full;this.navigate=navigate;
        repository=new SmartScheduleRepository(parent.getContext(),ExistingStudentEnrollmentRepository.identity(parent.getContext()));
    }
    /** Bấm widget: mở luôn màn điểm danh nếu đang tới giờ, còn không thì dừng ở trang chủ. */
    void openNextWhenReady() { openNext = true; }
    void start(){
        if(active)return;
        active=true;
        epoch++;
        if (!full) {
            View placeholder = LayoutInflater.from(parent.getContext()).inflate(R.layout.home_loading, parent, false);
            parent.addView(placeholder);
            placeholder.animate().alpha(1f).setDuration(180).start();
        }
        handler.post(tick);
    }
    void stop(){active=false;loading=false;navigating=false;epoch++;handler.removeCallbacksAndMessages(null);parent.removeAllViews();}
    void close(){stop();executor.shutdownNow();}
    void refresh(){
        if(!active||loading)return;loading=true;int run=epoch;
        executor.execute(()->{
            List<SmartSchedulePlanner.Occurrence> rows=null;
            try{rows=repository.panel(System.currentTimeMillis(),full);}catch(RuntimeException ignored){}
            List<SmartSchedulePlanner.Occurrence> ready=rows;
            Set<String> eligible = new HashSet<>(), checked = new HashSet<>();
            if (rows != null) for (SmartSchedulePlanner.Occurrence row : rows) {
                if (checked.add(row.course.id) && AttendanceRoster.hasStudents(parent.getContext(), row.course.id))
                    eligible.add(row.course.id);
            }
            int[] found=null;
            if(!full&&rows!=null&&!rows.isEmpty())try{found=repository.attendance(rows.get(0));}catch(RuntimeException ignored){}
            int[] attendance=found;
            handler.post(()->{loading=false;if(!active||run!=epoch)return;
                parent.removeAllViews();if(!repository.authorized())return;
                if (ready == null) {
                    if (full) QuickPanel.line(parent, parent.getContext().getString(R.string.schedule_error));
                    else homeFallback(R.string.schedule_error);
                    return;
                }
                long now=System.currentTimeMillis();int shown=0;
                for(SmartSchedulePlanner.Occurrence row:ready){
                    // Trang chủ luôn có buổi gần nhất; các buổi sau chỉ hiện khi sắp vào học.
                    if(!full&&shown>0&&!row.ongoing(now)&&row.start-now>60*SmartSchedulePlanner.MINUTE)continue;
                    SimpleDateFormat f=new SimpleDateFormat("EEE dd/MM HH:mm",new Locale("vi","VN"));f.setTimeZone(SmartSchedulePlanner.ZONE);
                    String time=f.format(new Date(row.start));
                    int label = row.end <= now ? R.string.schedule_ended
                            : row.ongoing(now) ? R.string.schedule_current : R.string.schedule_upcoming;
                    View button;
                    if (!full && shown == 0) button = homeRow(row, now, time, attendance);
                    else {
                        TextView link = (TextView) LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.home_schedule_link, parent, false);
                        link.setText(parent.getContext().getString(label, row.course.name, time));
                        if (!full) {
                            int soft = androidx.core.content.ContextCompat.getColor(parent.getContext(), R.color.iris_ink_soft);
                            link.setTextColor(soft);
                            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(link,
                                    android.content.res.ColorStateList.valueOf(soft));
                        }
                        if (full && row.ongoing(now)) link.setBackgroundResource(R.drawable.bg_modern_tint);
                        parent.addView(link);
                        button = link;
                    }
                    if (!eligible.contains(row.course.id)) {
                        button.setEnabled(false);
                        TextView action = button.findViewById(R.id.homeAction);
                        if (action != null) action.setText("Thêm sinh viên trong Môn học");
                        else if (button instanceof TextView) ((TextView) button).append("\nChưa có sinh viên");
                        openNext = false;
                        shown++;
                        if (!full && shown == 3) break;
                        continue;
                    }
                    button.setOnClickListener(v->{if(navigating||!repository.authorized())return;navigating=true;int navigationEpoch=epoch;
                        // Re-read at tap time: assignment/semester/timetable may have changed since rendering.
                        executor.execute(()->{boolean valid=false;
                            try{for(SmartSchedulePlanner.Occurrence latest:repository.panel(System.currentTimeMillis(),full))if(latest.key().equals(row.key()))valid=true;}catch(RuntimeException ignored){}
                            boolean accepted=valid;handler.post(()->{if(navigationEpoch!=epoch)return;if(active&&accepted&&repository.authorized())
                                try {
                                    Intent target = SmartScheduleRepository.destination(parent.getContext(), row.course.id);
                                    if (!AttendanceRoster.requireStudents(parent.getContext(), row.course.id)) {
                                        navigating = false;
                                        refresh();
                                        return;
                                    }
                                    if (!full && nearlyTime(row)) target.putExtra(
                                            StudentListActivity.EXTRA_QUICK_FILTER, StudentListActivity.QUICK_NOT_ATTENDED);
                                    navigate.open(target);
                                }catch(SecurityException ignored){navigating=false;}
                                else {
                                    navigating=false;
                                    if (active) AppNotice.makeText(parent.getContext(), R.string.schedule_error, Toast.LENGTH_SHORT).show();
                                }});
                        });
                    });
                    if (openNext) {
                        openNext = false;
                        if (nearlyTime(row)) button.performClick();
                    }
                    shown++;if(!full&&shown==3)break;
                }
                if (shown == 0) {
                    if (full) QuickPanel.line(parent, parent.getContext().getString(R.string.quick_no_class));
                    else homeFallback(R.string.home_empty);
                }
            });
        });
    }

    private View homeBanner() {
        View banner = LayoutInflater.from(parent.getContext()).inflate(R.layout.home_schedule_action, parent, false);
        parent.addView(banner);
        return banner;
    }

    private View homeRow(SmartSchedulePlanner.Occurrence row, long now, String time, int[] attendance) {
        View banner = homeBanner();
        boolean ended = row.end <= now;
        boolean current = row.ongoing(now);
        if (attendance != null && attendance[1] > 0) {
            // Chưa tới giờ thì chỉ hiện sĩ số; tới giờ rồi mỗi vạch sáng là một sinh viên đã điểm danh.
            boolean counting = ended || attendance[0] > 0 || nearlyTime(row);
            banner.<IrisRing>findViewById(R.id.homeRing).show(attendance[1], attendance[0],
                    String.valueOf(counting ? attendance[0] : attendance[1]), counting
                            ? parent.getContext().getString(R.string.ring_of_students, attendance[1])
                            : parent.getContext().getString(R.string.ring_students));
        } else banner.findViewById(R.id.homeRing).setVisibility(View.GONE);
        ((TextView) banner.findViewById(R.id.homePhase)).setText(ended ? R.string.home_finished
                : current ? R.string.home_now : R.string.home_next);
        ((TextView) banner.findViewById(R.id.homeClass)).setText(row.course.name);
        ((TextView) banner.findViewById(R.id.homeTime)).setText(ended ? time
                : time + " • " + remaining(current ? row.end - now : row.start - now, current));
        ((TextView) banner.findViewById(R.id.homeAction)).setText(ended ? R.string.home_review
                : nearlyTime(row) ? R.string.home_attend : R.string.home_view);
        return banner;
    }

    private static boolean nearlyTime(SmartSchedulePlanner.Occurrence row) {
        long now = System.currentTimeMillis();
        return row.ongoing(now) || row.start > now && row.start - now <= 60 * SmartSchedulePlanner.MINUTE;
    }

    /** "còn 2 giờ 15 phút", "còn 3 ngày"; buổi đang học thì là thời gian tới lúc tan. */
    static String remaining(long millis, boolean ongoing) {
        long minutes = Math.max(1, (millis + SmartSchedulePlanner.MINUTE - 1) / SmartSchedulePlanner.MINUTE);
        String text = minutes >= 1440 ? minutes / 1440 + " ngày"
                : minutes >= 60 ? minutes / 60 + " giờ" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " phút")
                : minutes + " phút";
        return ongoing ? "tan lớp sau " + text : "còn " + text;
    }

    private void homeFallback(int message) {
        View banner = homeBanner();
        banner.findViewById(R.id.homeRing).setVisibility(View.GONE);
        banner.findViewById(R.id.homePhase).setVisibility(View.GONE);
        banner.findViewById(R.id.homeTime).setVisibility(View.GONE);
        TextView title = banner.findViewById(R.id.homeClass);
        title.setTextSize(18);
        title.setText(message);
        ((TextView) banner.findViewById(R.id.homeAction)).setText(R.string.home_choose);
        banner.setOnClickListener(v -> parent.getRootView().findViewById(R.id.cardMonHoc).performClick());
    }
}
