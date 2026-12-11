package com.iritech.irissample;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.github.mikephil.charting.charts.BarChart;
import com.github.mikephil.charting.data.*;
import java.util.*;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Read-only analytics built exclusively from validated, fully paged course session reports. */
public class AttendanceInsightsActivity extends AppCompatActivity {
    private String subject;
    private Bundle identity;
    private AttendanceSessionRepository repository;
    private Call<AttendanceSessionRepository.Report> pending;
    private LinearLayout content, results;
    private TextView status;
    private EditText threshold;
    private EditText fromField,toField;
    private String reportFrom,reportTo,reportStudent;
    private AttendanceGradeFields gradeFields;
    private AttendanceGradePolicy gradePolicy;
    private Button reload;
    private int generation;
    private double cutoff = 20;
    private final List<AttendanceSessionRepository.ReportRow> totals = new ArrayList<>();
    private final List<Double> weekly = new ArrayList<>();
    private final List<String> weeks = new ArrayList<>();
    private final Set<String> pageIds = new HashSet<>();
    private long eligible, present;
    private int expectedTotal = -1, opened = -1;

    static Intent intent(android.content.Context context, String subject) {
        return new Intent(context, AttendanceInsightsActivity.class).putExtra("subject_id", subject)
                .putExtra("identity", AttendanceSessionRepository.identity(context));
    }
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved); getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        subject = getIntent().getStringExtra("subject_id"); identity = getIntent().getBundleExtra("identity");
        if (identity == null || subject == null) { finish(); return; }
        try { repository = createRepository(subject, identity); }
        catch (IllegalArgumentException error) { finish(); return; }
        if (!allowed()) { finish(); return; }
        try{
            reportStudent=AttendanceReportFilter.student(getIntent());
            AttendanceReportFilter.requireStudent(this,subject,reportStudent);
            reportFrom=AttendanceReportFilter.date(saved==null?getIntent().getStringExtra("assistant_from"):saved.getString("insights_from"));
            reportTo=AttendanceReportFilter.date(saved==null?getIntent().getStringExtra("assistant_to"):saved.getString("insights_to"));
            AttendanceReportFilter.dates(reportFrom,reportTo);
        }catch(IllegalArgumentException|SecurityException error){finish();return;}
        content = FeatureUi.screen(this, getString(R.string.insights_title));
        FeatureUi.explain(FeatureUi.text(content, getString(R.string.insights_notice)));
        fromField=dateInput(R.string.report_filter_from,reportFrom);toField=dateInput(R.string.report_filter_to,reportTo);
        if(reportStudent!=null)FeatureUi.text(content,getString(R.string.report_filter_student,reportStudent));
        TextView label = FeatureUi.text(content, getString(R.string.insights_threshold)); FeatureUi.label(label);
        threshold = new EditText(this); threshold.setId(android.view.View.generateViewId()); label.setLabelFor(threshold.getId());
        threshold.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        threshold.setText(saved == null ? "20" : saved.getString("threshold", "20")); FeatureUi.input(threshold); content.addView(threshold);
        gradePolicy=AttendanceGradeSettings.load(this,subject);
        gradeFields=new AttendanceGradeFields(content,gradePolicy,saved);
        status = FeatureUi.text(content, ""); FeatureUi.status(status);
        reload = FeatureUi.button(content, getString(R.string.session_reload)); reload.setOnClickListener(v -> load());
        results = new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL); content.addView(results);
        load();
    }
    private boolean allowed() { return !isFinishing() && !isDestroyed() && repository != null && repository.authorized(); }
    protected AttendanceSessionRepository createRepository(String subject, Bundle identity) {
        return new AttendanceSessionRepository(this, subject, identity);
    }
    private void load() {
        if (!allowed()) { finish(); return; }
        try { cutoff = Double.parseDouble(threshold.getText().toString().trim());
            if (Double.isNaN(cutoff) || cutoff < 1 || cutoff > 100) throw new NumberFormatException();
        } catch (NumberFormatException error) { threshold.setError(getString(R.string.insights_threshold)); return; }
        try{
            reportFrom=AttendanceReportFilter.date(fromField.getText().toString());reportTo=AttendanceReportFilter.date(toField.getText().toString());
            AttendanceReportFilter.dates(reportFrom,reportTo);AttendanceReportFilter.requireStudent(this,subject,reportStudent);
            gradePolicy=gradeFields.read();AttendanceGradeSettings.save(this,subject,gradePolicy);
        }catch(IllegalArgumentException error){status.setText(R.string.report_filter_invalid);return;}
        catch(SecurityException error){finish();return;}
        generation++; if (pending != null) pending.cancel();
        totals.clear(); weekly.clear(); weeks.clear(); results.removeAllViews(); resetPage();
        editing(false); status.setText(R.string.insights_loading); fetch(1, -1, generation, reportFrom, reportTo);
    }
    private EditText dateInput(int label,String value){
        TextView title=FeatureUi.text(content,getString(label));FeatureUi.label(title);
        EditText input=new EditText(this);input.setId(android.view.View.generateViewId());title.setLabelFor(input.getId());input.setSingleLine(true);
        input.setSaveEnabled(false);input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(10)});input.setText(value==null?"":value);FeatureUi.input(input);content.addView(input);return input;
    }
    private void editing(boolean value){reload.setEnabled(value);threshold.setEnabled(value);fromField.setEnabled(value);toField.setEnabled(value);gradeFields.enabled(value);}
    private void resetPage() { pageIds.clear(); expectedTotal = -1; opened = -1; eligible = 0; present = 0; }

    private void week(int index, int request) {
        if (!allowed() || request != generation) return;
        if (index == 4) { render(); return; }
        Calendar start = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        start.set(Calendar.HOUR_OF_DAY, 0); start.set(Calendar.MINUTE, 0); start.set(Calendar.SECOND, 0); start.set(Calendar.MILLISECOND, 0);
        int sinceMonday = (start.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        start.add(Calendar.DAY_OF_MONTH, -sinceMonday - (3-index)*7);
        Calendar end = (Calendar) start.clone(); end.add(Calendar.DAY_OF_MONTH, 6);
        java.text.SimpleDateFormat formatter = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        formatter.setTimeZone(TimeZone.getTimeZone("UTC"));
        String from = formatter.format(start.getTime()), to = formatter.format(end.getTime());
        weeks.add(from); resetPage(); fetch(1, index, request, from, to);
    }

    private void fetch(int page, int week, int request, String from, String to) {
        if (!allowed() || request != generation) return;
        try { AttendanceReportFilter.requireStudent(this,subject,reportStudent);pending = repository.report(page, from, to,reportStudent,null); }
        catch (SecurityException error) { finish(); return; }
        pending.enqueue(new Callback<AttendanceSessionRepository.Report>() {
            public void onResponse(Call<AttendanceSessionRepository.Report> call, Response<AttendanceSessionRepository.Report> response) {
                if (!allowed() || request != generation) return;
                try {
                    if (!response.isSuccessful() || response.body() == null) throw new IllegalArgumentException();
                    AttendanceReportFilter.requireStudent(AttendanceInsightsActivity.this,subject,reportStudent);
                    var report = response.body(); report.validate(subject, page, from, to,reportStudent,null);
                    if (expectedTotal < 0) { expectedTotal = report.total; opened = report.opened_sessions; }
                    if (expectedTotal != report.total || opened != report.opened_sessions) throw new IllegalArgumentException();
                    for (var row : report.students) {
                        if (!pageIds.add(row.student_id)) throw new IllegalArgumentException();
                        eligible += row.eligible_sessions; present += row.present_sessions;
                        if (week < 0) totals.add(row);
                    }
                    if (pageIds.size() > report.total) throw new IllegalArgumentException();
                    if (pageIds.size() < report.total) {
                        if (report.students.isEmpty() || page >= 100) throw new IllegalArgumentException();
                        fetch(page+1, week, request, from, to); return;
                    }
                    if (week < 0 &&(reportFrom!=null||reportTo!=null)){
                        weeks.add((reportFrom==null?"…":reportFrom)+" → "+(reportTo==null?"…":reportTo));
                        weekly.add(eligible==0?null:100d*present/eligible);render();
                    }
                    else if (week < 0) week(0, request);
                    else { weekly.add(eligible == 0 ? null : 100d * present / eligible); week(week+1, request); }
                } catch (IllegalArgumentException|SecurityException error) { failed(); }
                finally { if (response.errorBody() != null) response.errorBody().close(); }
            }
            public void onFailure(Call<AttendanceSessionRepository.Report> call, Throwable error) {
                if (allowed() && request == generation) failed();
            }
        });
    }
    private void failed() { results.removeAllViews(); status.setText(R.string.insights_error); editing(true); }

    private void render() {
        if (!allowed()) return;
        editing(true); status.setText(R.string.insights_loaded); results.removeAllViews();
        BarChart chart = new BarChart(this); List<BarEntry> bars = new ArrayList<>();
        for (int i = 0; i < weekly.size(); i++) {
            Double value = weekly.get(i);
            FeatureUi.text(results, weeks.get(i) + " UTC: " + (value == null ? getString(R.string.insights_no_data)
                    : String.format(Locale.getDefault(), "%.2f%%", value)));
            if (value != null) bars.add(new BarEntry(i, value.floatValue()));
        }
        if (!bars.isEmpty()) {
            BarDataSet data = new BarDataSet(bars, getString(R.string.insights_present));
            data.setColor(androidx.core.content.ContextCompat.getColor(this, R.color.colorPrimaryDark));
            chart.setData(new BarData(data)); chart.getDescription().setEnabled(false);
            chart.getAxisLeft().setAxisMinimum(0); chart.getAxisLeft().setAxisMaximum(100); chart.getAxisRight().setEnabled(false);
            chart.getXAxis().setGranularity(1); chart.getXAxis().setValueFormatter(new com.github.mikephil.charting.formatter.ValueFormatter() {
                @Override public String getFormattedValue(float value) { int index = Math.round(value); return index >= 0 && index < weeks.size() ? weeks.get(index) : ""; }
            });
            chart.setContentDescription(getString(R.string.insights_chart)); results.addView(chart, new LinearLayout.LayoutParams(-1, FeatureUi.dp(this, 240)));
        }
        List<String> warnings = new ArrayList<>();
        FeatureUi.heading(FeatureUi.text(results,getString(R.string.grade_title)));
        FeatureUi.text(results,gradePolicy.description());FeatureUi.text(results,getString(R.string.grade_notice));
        for (var row : totals) {
            Double score=gradePolicy.score(row.counts.get("ON_TIME"),row.counts.get("LATE"),row.counts.get("EXCUSED"),row.counts.get("ABSENT"));
            FeatureUi.text(results,getString(R.string.grade_row,row.student_id,score==null?getString(R.string.grade_unknown):String.format(Locale.getDefault(),"%.2f",score),
                    row.counts.get("ON_TIME"),row.counts.get("LATE"),row.counts.get("EXCUSED"),row.counts.get("ABSENT"),row.counts.get("UNRECORDED")));
            int absent = row.counts.get("ABSENT");
            if (AttendanceWarning.flagged(absent, row.eligible_sessions, cutoff)) {
                String warning = getString(R.string.insights_warning, row.student_id, absent, row.eligible_sessions,
                        String.format(Locale.getDefault(), "%.2f", 100d*absent/row.eligible_sessions));
                warnings.add(warning); FeatureUi.text(results, warning);
            }
        }
        FeatureUi.button(results,getString(R.string.grade_export_pdf)).setOnClickListener(v->{
            if(!allowed())return;
            AttendanceGradeSettings.save(this,subject,gradePolicy);
            startActivity(AttendancePdfActivity.intent(this,subject).putExtra("assistant_from",reportFrom)
                    .putExtra("assistant_to",reportTo).putExtra("assistant_student",reportStudent));
        });
        if (warnings.isEmpty()) FeatureUi.text(results, getString(R.string.insights_no_warning));
        else FeatureUi.button(results, getString(R.string.insights_email)).setOnClickListener(v -> {
            if (!allowed()) { finish(); return; }
            StringBuilder body = new StringBuilder(getString(R.string.insights_notice)).append("\n").append(subject).append("\n");
            for (String warning : warnings) body.append(warning).append('\n');
            new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.insights_email)
                    .setMessage(body.toString()).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.insights_draft, (d,w) -> {
                        if (!allowed()) return;
                        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.insights_title) + " - " + subject)
                                .putExtra(Intent.EXTRA_TEXT, body.toString());
                        try { startActivity(intent); } catch (android.content.ActivityNotFoundException error) { status.setText(R.string.insights_no_email); }
                    }).show();
        });
    }
    @Override protected void onResume() { super.onResume(); if (repository != null && !allowed()) finish(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        if(gradeFields!=null)gradeFields.save(state);
        if(fromField!=null){state.putString("insights_from",fromField.getText().toString());state.putString("insights_to",toField.getText().toString());}
        if (threshold != null) state.putString("threshold", threshold.getText().toString()); super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() { generation++; if (pending != null) pending.cancel(); super.onDestroy(); }
}
