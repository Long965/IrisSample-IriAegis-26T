package com.iritech.irissample;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import java.text.DateFormat;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Staff session management. Legacy daily attendance remains a separate course-detail entry. */
public class AttendanceSessionActivity extends AppCompatActivity {
    private AttendanceContextGuard.Monitor contextMonitor;
    private static final String[] STATUSES = {"ON_TIME", "LATE", "ABSENT", "EXCUSED"};
    private static final String[] ROSTER_STATUSES = {"", "ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"};
    private String rosterQuery = "";
    private int rosterStatus, rosterOrder, rosterPage = 1;
    private AttendanceSessionRepository repository;
    private String subjectId, selectedId;
    private AttendanceSessionRepository.Session selected;
    private AttendanceSessionRepository.SessionList listing;
    private AttendanceSessionRepository.Results results;
    private LinearLayout body;
    private TextView message;
    private Button refresh;
    private Call<?> pending;
    private AlertDialog dialog;
    private android.app.Dialog picker;
    private boolean busy, needsReload;
    private volatile boolean destroyed;
    private int page = 1, requestGeneration;
    private Calendar start = Calendar.getInstance(), end = Calendar.getInstance();
    private String draftTitle = "";
    private static final int SAVE_REPORT = 71;
    private static final int CHECK_SESSION_FACE = 72;
    private String faceStudent;
    private AttendanceSessionRepository.Session faceSession;
    private boolean reportMode;
    private boolean teacherReport;
    private int reportPage = 1;
    private String reportFrom, reportTo, reportStudent, reportSession, reportSessionTitle;
    private boolean choosingReportDestination;
    private volatile okhttp3.ResponseBody exportBody;
    private final java.util.concurrent.ExecutorService exportWorker = java.util.concurrent.Executors.newSingleThreadExecutor();

    static Intent intent(Context context, String subject) {
        return new Intent(context, AttendanceSessionActivity.class).putExtra("subject_id", subject)
                .putExtra("identity", AttendanceSessionRepository.identity(context));
    }

    static Intent reportIntent(Context context, String subject) {
        return intent(context, subject).putExtra("report_mode", true);
    }

    static Intent teacherReportIntent(Context context, String teacher) {
        return reportIntent(context, teacher).putExtra("teacher_report", true);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        subjectId = getIntent().getStringExtra("subject_id");
        reportMode = getIntent().getBooleanExtra("report_mode", false);
        reportStudent = reportMode ? getIntent().getStringExtra("report_student") : null;
        teacherReport = getIntent().getBooleanExtra("teacher_report", false);
        if(state==null&&reportMode&&!teacherReport){
            try{
                reportFrom=AttendanceReportFilter.date(getIntent().getStringExtra("assistant_from"));
                reportTo=AttendanceReportFilter.date(getIntent().getStringExtra("assistant_to"));
                AttendanceReportFilter.dates(reportFrom,reportTo);
                if(getIntent().hasExtra("assistant_student"))reportStudent=AttendanceReportFilter.student(getIntent());
            }catch(IllegalArgumentException error){finish();return;}
        }
        Bundle identity = getIntent().getBundleExtra("identity");
        if (identity == null || subjectId == null) { finish(); return; }
        start.set(Calendar.SECOND, 0); start.set(Calendar.MILLISECOND, 0);
        end.setTimeInMillis(start.getTimeInMillis()); end.add(Calendar.HOUR_OF_DAY, 1);
        if (state != null) {
            reportMode = state.getBoolean("report_mode"); reportPage = Math.max(1, state.getInt("report_page", 1));
            reportFrom = state.getString("report_from"); reportTo = state.getString("report_to");
            reportStudent = state.getString("report_student"); reportSession = state.getString("report_session");
            reportSessionTitle = state.getString("report_session_title");
            page = Math.max(1, state.getInt("page", 1)); selectedId = state.getString("selected");
            draftTitle = state.getString("title", "");
            rosterQuery = state.getString("roster_query", "");
            rosterStatus = Math.max(0, Math.min(ROSTER_STATUSES.length - 1, state.getInt("roster_status")));
            rosterOrder = Math.max(0, Math.min(3, state.getInt("roster_order")));
            rosterPage = Math.max(1, state.getInt("roster_page", 1));
            start.setTimeInMillis(state.getLong("start", start.getTimeInMillis()));
            end.setTimeInMillis(state.getLong("end", end.getTimeInMillis()));
        }
        if (teacherReport) {
            reportMode = true;
            reportSession = null; reportSessionTitle = null;
        }
        LinearLayout root = FeatureUi.screen(this, getString(teacherReport ? R.string.teacher_report_title
                : reportMode ? R.string.session_report : R.string.session_title));
        FeatureUi.heading(text(root, subjectId));
        text(root, getString(R.string.session_online_notice));
        if (teacherReport) text(root, getString(R.string.teacher_report_scope));
        if (!teacherReport) button(root, getString(R.string.context_title),
                () -> { if (allowed()) startActivity(AttendanceContextActivity.intent(this, subjectId)); });
        boolean server = new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode();
        if (!teacherReport) button(root, getString(R.string.insights_title),
                () -> { if (allowed()) startActivity(AttendanceInsightsActivity.intent(this, subjectId)); })
                .setVisibility(server ? View.VISIBLE : View.GONE);
        if (!teacherReport) button(root,getString(R.string.pdf_title),
                () -> {if(allowed())startActivity(AttendancePdfActivity.intent(this,subjectId));});
        if (!teacherReport) button(root,getString(R.string.cross_title),
                () -> {if(allowed())startActivity(CrossDeviceActivity.intent(this,subjectId));})
                .setVisibility(server ? View.VISIBLE : View.GONE);
        message = text(root, ""); FeatureUi.status(message);
        refresh = button(root, getString(R.string.session_reload), this::load);
        refresh.setId(R.id.sessionReload);
        body = column(); root.addView(body);
        try {
            repository = createRepository(subjectId, identity);
            if(getIntent().getStringExtra("assistant_student")!=null)
                AttendanceReportFilter.requireStudent(this,subjectId,reportStudent);
            if (!allowed()) return;
            load();
        } catch (IllegalArgumentException invalid) { message.setText(R.string.session_invalid_server); refresh.setEnabled(false); }
        catch(SecurityException invalid){finish();}
    }

    protected AttendanceSessionRepository createRepository(String subject, Bundle identity) {
        return new AttendanceSessionRepository(this, subject, identity, null, teacherReport);
    }

    private boolean allowed() {
        if (destroyed) return false;
        if (repository != null && repository.authorized()) return true;
        body.removeAllViews(); if (dialog != null) dialog.dismiss();
        if (picker != null) picker.dismiss(); finish(); return false;
    }
    private LinearLayout column() {
        LinearLayout value = new LinearLayout(this); value.setOrientation(LinearLayout.VERTICAL); return value;
    }
    private TextView text(LinearLayout parent, String value) {
        return FeatureUi.text(parent, value);
    }
    private Button button(LinearLayout parent, String label, Runnable action) {
        Button value = FeatureUi.button(parent, label);
        value.setOnClickListener(v -> { if (!busy && allowed()) action.run(); }); return value;
    }
    private void enable(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) enable(group.getChildAt(i), enabled);
        }
    }

    private interface Reply<T> { void accept(T value); }

    private <T> void execute(Call<T> call, boolean write, Reply<T> success) {
        busy = true; enable(body, false); refresh.setEnabled(false);
        message.setText(R.string.session_loading); pending = call; int request = ++requestGeneration;
        call.enqueue(new Callback<T>() {
            @Override public void onResponse(Call<T> c, Response<T> response) {
                if (request != requestGeneration || !allowed()) {
                    if (response.body() instanceof okhttp3.ResponseBody) ((okhttp3.ResponseBody) response.body()).close();
                    if (response.errorBody() != null) response.errorBody().close();
                    return;
                }
                busy = false; pending = null; refresh.setEnabled(true);
                if (response.isSuccessful() && response.body() != null) {
                    try { success.accept(response.body()); }
                    catch (IllegalArgumentException invalid) { failed(R.string.session_invalid_response); }
                } else if (response.code() == 401 || response.code() == 403) {
                    body.removeAllViews(); needsReload = true; message.setText(R.string.session_denied);
                } else failed(response.code() == 409 ? R.string.session_conflict
                        : response.code() == 400 || response.code() == 422 ? R.string.session_validation
                        : write ? R.string.session_write_unknown : R.string.session_load_failed);
                if (response.errorBody() != null) response.errorBody().close();
            }
            @Override public void onFailure(Call<T> c, Throwable error) {
                if (request != requestGeneration || !allowed()) return;
                busy = false; pending = null; refresh.setEnabled(true);
                failed(write ? R.string.session_write_unknown : R.string.session_load_failed);
            }
        });
    }
    private void failed(int resource) {
        needsReload = true; enable(body, false); message.setText(resource);
    }
    private void load() {
        if (busy || !allowed()) return;
        FeatureUi.title(this, teacherReport ? R.string.teacher_report_title
                : reportMode ? R.string.session_report : R.string.session_title);
        if (reportMode) { loadReport(); return; }
        execute(repository.list(page), false, value -> {
            if (value.sessions == null || value.page != page || value.page_size != 20 || value.total < 0)
                throw new IllegalArgumentException();
            for (AttendanceSessionRepository.Session row : value.sessions) validate(row);
            listing = value; selected = null; results = null;
            for (AttendanceSessionRepository.Session row : value.sessions)
                if (row.session_id.equals(selectedId)) selected = row;
            if (selected != null) loadResults();
            else { selectedId = null; needsReload = false; render(); }
        });
    }
    private void validate(AttendanceSessionRepository.Session row) {
        if (row == null || row.session_id == null || !subjectId.equals(row.subject_id)
                || row.title == null || row.starts_at == null || row.ends_at == null || row.version < 0
                || !("DRAFT".equals(row.state) || "OPEN".equals(row.state) || "CLOSED".equals(row.state)))
            throw new IllegalArgumentException();
    }
    private void loadResults() {
        AttendanceSessionRepository.Session requested = selected;
        execute(repository.results(requested), false, value -> {
            validate(value.session);
            if (!requested.session_id.equals(value.session.session_id) || value.results == null
                    || value.summary == null || value.summary.counts == null
                    || value.summary.roster_count != value.results.size()) throw new IllegalArgumentException();
            java.util.HashSet<String> ids = new java.util.HashSet<>();
            for (AttendanceSessionRepository.ResultRow row : value.results) {
                if (row == null || row.student_id == null || !ids.add(row.student_id)) throw new IllegalArgumentException();
                if (row.result != null && (!row.student_id.equals(row.result.student_id)
                        || !requested.session_id.equals(row.result.session_id) || row.result.version < 1))
                    throw new IllegalArgumentException();
            }
            selected = value.session; results = value; needsReload = false; render();
        });
    }
    private void render() {
        body.removeAllViews(); message.setText(R.string.session_loaded);
        refresh.setContentDescription(getString(R.string.session_reload));
        button(body, getString(R.string.session_report), () -> { reportMode = true; reportPage = 1; load(); });
        FeatureUi.primary(button(body, getString(R.string.session_create), this::createDialog));
        if (listing == null || listing.sessions.isEmpty()) text(body, getString(R.string.session_empty));
        if (listing != null) {
            text(body, getString(R.string.session_page, page, listing.total));
            if (page > 1) button(body, getString(R.string.session_previous), () -> { page--; selectedId = null; load(); });
            if ((long) page * listing.page_size < listing.total)
                button(body, getString(R.string.session_next), () -> { page++; selectedId = null; load(); });
            for (AttendanceSessionRepository.Session row : listing.sessions) {
                button(body, row.title + " · " + label(row.state) + "\n" + displayTime(row.starts_at)
                        + " — " + displayTime(row.ends_at), () -> {
                    selected = row; selectedId = row.session_id; rosterPage = 1; loadResults();
                });
            }
        }
        if (selected == null || results == null) return;
        text(body, selected.title + " · " + label(selected.state)).setTextSize(20);
        if ("OPEN".equals(selected.state)) button(body,getString(R.string.qr_teacher_title),()->{
            if(!busy&&allowed()&&!needsReload)startActivity(TeacherQrActivity.intent(this,subjectId,selected));
        });
        FeatureUi.primary(button(body, getString("OPEN".equals(selected.state) ? R.string.session_close
                : "CLOSED".equals(selected.state) ? R.string.session_reopen : R.string.session_open), this::confirmState));
        text(body, getString(R.string.session_roster_frozen));
        StringBuilder counts = new StringBuilder(getString(R.string.session_roster_count, results.summary.roster_count));
        for (String status : new String[]{"ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"}) {
            Integer count = results.summary.counts.get(status);
            if (count == null || count < 0) { failed(R.string.session_invalid_response); return; }
            counts.append("\n").append(label(status)).append(": ").append(count);
        }
        text(body, counts.toString());
        button(body, getString(R.string.session_roster_filter), this::rosterFilterDialog);
        if (results.results.isEmpty()) text(body, getString(R.string.session_roster_empty));
        java.util.ArrayList<AttendanceSessionRepository.ResultRow> filtered = new java.util.ArrayList<>();
        java.util.ArrayList<String> names = new java.util.ArrayList<>(), codes = new java.util.ArrayList<>();
        for (AttendanceSessionRepository.ResultRow row : results.results) {
            if (rosterStatus != 0 && !ROSTER_STATUSES[rosterStatus].equals(row.status)) continue;
            if (!VietnameseStringUtils.containsIgnoreCaseAndAccents(row.full_name, rosterQuery)
                    && !VietnameseStringUtils.containsIgnoreCaseAndAccents(row.student_id, rosterQuery)) continue;
            filtered.add(row); names.add(row.full_name); codes.add(row.student_id);
        }
        List<Integer> order = StudentListOrder.indices(names, codes, rosterOrder);
        rosterPage = Math.min(rosterPage, Math.max(1, (filtered.size() + 19) / 20));
        text(body, getString(R.string.session_roster_filtered, rosterPage, filtered.size(), results.summary.roster_count));
        if (rosterPage > 1) button(body, getString(R.string.session_previous), () -> { rosterPage--; render(); })
                .setTag("roster-previous");
        if (rosterPage * 20 < filtered.size()) button(body, getString(R.string.session_next), () -> { rosterPage++; render(); })
                .setTag("roster-next");
        if (filtered.isEmpty() && !results.results.isEmpty()) text(body, getString(R.string.student_search_empty));
        for (int i = (rosterPage - 1) * 20; i < Math.min(rosterPage * 20, order.size()); i++) {
            AttendanceSessionRepository.ResultRow row = filtered.get(order.get(i));
            text(body, row.student_id + " · " + (row.full_name == null ? "" : row.full_name)
                    + "\n" + label(row.status) + (row.result == null ? "" : " · " + label(row.result.method)))
                    .setTag("roster-student-" + row.student_id);
            if ("OPEN".equals(selected.state) && row.result == null)
                button(body, getString(R.string.session_face_checkin), () -> faceDialog(row));
            if (selected.opened_at != null) {
                button(body, getString(R.string.session_correct), () -> correctionDialog(row));
                button(body, getString(R.string.session_history), () -> history(row));
            }
        }
        enable(body, !needsReload);
    }

    private void rosterFilterDialog() {
        LinearLayout content = column();
        EditText query = new EditText(this); FeatureUi.input(query); query.setSingleLine(true);
        query.setHint(R.string.student_existing_search); query.setText(rosterQuery);
        query.setTag("roster-query"); content.addView(query);
        FeatureUi.label(text(content, getString(R.string.session_roster_status)));
        Spinner status = new Spinner(this); status.setTag("roster-status"); FeatureUi.spinner(status);
        String[] labels = new String[ROSTER_STATUSES.length];
        labels[0] = getString(R.string.session_roster_all);
        for (int i = 1; i < labels.length; i++) labels[i] = label(ROSTER_STATUSES[i]);
        ArrayAdapter<String> statusChoices = new ArrayAdapter<>(this, R.layout.item_instructor_selected, labels);
        statusChoices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        status.setAdapter(statusChoices);
        status.setSelection(rosterStatus); content.addView(status);
        FeatureUi.label(text(content, getString(R.string.student_sort_label)));
        Spinner sort = new Spinner(this); sort.setTag("roster-sort"); FeatureUi.spinner(sort);
        ArrayAdapter<CharSequence> sortChoices = ArrayAdapter.createFromResource(this, R.array.student_sort_options,
                R.layout.item_instructor_selected);
        sortChoices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        sort.setAdapter(sortChoices);
        sort.setSelection(rosterOrder); content.addView(sort);
        dialog = new AlertDialog.Builder(this).setTitle(R.string.session_roster_filter).setView(scrollable(content))
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.session_roster_clear, (d, w) -> {
                    if (!allowed()) return;
                    rosterQuery = ""; rosterStatus = 0; rosterOrder = 0; rosterPage = 1; render();
                })
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    if (!allowed()) return;
                    rosterQuery = query.getText().toString().trim(); rosterStatus = status.getSelectedItemPosition();
                    rosterOrder = sort.getSelectedItemPosition(); rosterPage = 1; render();
                }).show();
    }

    private void loadReport() {
        final String from = reportFrom, to = reportTo, student = reportStudent, session = reportSession;
        final int requestedPage = reportPage;
        execute(repository.report(requestedPage, from, to, student, session), false, value -> {
            value.validateScope(subjectId, teacherReport, requestedPage, from, to, student, session);
            needsReload = false; body.removeAllViews(); message.setText(R.string.session_loaded);
            if (!teacherReport) button(body, getString(R.string.session_report_back), () -> { reportMode = false; load(); });
            text(body, getString(R.string.session_report_opened, value.opened_sessions)).setTextSize(20);
            text(body, getString(R.string.session_report_denominator));
            text(body, getString(R.string.session_report_dates_notice));
            button(body, getString(R.string.session_report_student, student == null
                    ? getString(R.string.session_report_any_date) : student), this::pickReportStudent);
            if (!teacherReport) button(body, getString(R.string.session_report_session, session == null
                    ? getString(R.string.session_report_any_date) : reportSessionTitle), () -> pickReportSession(1));
            if (student != null || session != null) button(body, getString(R.string.session_report_clear_identity), () -> {
                reportStudent = null; reportSession = null; reportSessionTitle = null; reportPage = 1; load();
            });
            button(body, getString(R.string.session_report_from, from == null ? getString(R.string.session_report_any_date) : from),
                    () -> pickReportDate(true));
            button(body, getString(R.string.session_report_to, to == null ? getString(R.string.session_report_any_date) : to),
                    () -> pickReportDate(false));
            if (from != null || to != null) button(body, getString(R.string.session_report_clear_dates), () -> {
                reportFrom = null; reportTo = null; reportPage = 1; load();
            });
            button(body, getString(R.string.session_report_export), this::chooseReportDestination);
            text(body, getString(R.string.session_page, reportPage, value.total));
            if (reportPage > 1) button(body, getString(R.string.session_previous), () -> { reportPage--; load(); });
            if ((long) reportPage * value.page_size < value.total)
                button(body, getString(R.string.session_next), () -> { reportPage++; load(); });
            if (value.students.isEmpty()) text(body, getString(R.string.session_report_empty));
            for (AttendanceSessionRepository.ReportRow row : value.students) {
                StringBuilder summary = new StringBuilder(row.student_id).append("\n")
                        .append(getString(R.string.session_report_present, row.present_sessions,
                                row.eligible_sessions, String.format(Locale.getDefault(), "%.2f", row.present_percent)));
                for (String status : new String[]{"ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"})
                    summary.append("\n").append(label(status)).append(": ").append(row.counts.get(status));
                text(body, summary.toString());
                addReportChart(row, summary.toString());
            }
        });
    }

    private void addReportChart(AttendanceSessionRepository.ReportRow row, String description) {
        com.github.mikephil.charting.charts.PieChart chart =
                new com.github.mikephil.charting.charts.PieChart(this);
        java.util.ArrayList<com.github.mikephil.charting.data.PieEntry> entries = new java.util.ArrayList<>();
        java.util.ArrayList<Integer> colors = new java.util.ArrayList<>();
        String[] statuses = {"ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"};
        int[] palette = {getColor(R.color.colorSuccess), getColor(R.color.colorWarning),
                getColor(R.color.colorError), getColor(R.color.colorIris), getColor(R.color.colorTextSecondary)};
        for (int i = 0; i < statuses.length; i++) {
            int count = row.counts.get(statuses[i]);
            if (count == 0) continue;
            entries.add(new com.github.mikephil.charting.data.PieEntry(count, label(statuses[i])));
            colors.add(palette[i]);
        }
        com.github.mikephil.charting.data.PieDataSet data =
                new com.github.mikephil.charting.data.PieDataSet(entries, "");
        data.setColors(colors);
        // Exact counts remain in the adjacent accessible summary. Avoid rounded slice labels.
        data.setDrawValues(false);
        chart.setData(new com.github.mikephil.charting.data.PieData(data));
        chart.setDrawEntryLabels(false);
        chart.setUsePercentValues(false);
        chart.setRotationEnabled(false);
        chart.setHighlightPerTapEnabled(false);
        chart.getDescription().setEnabled(false);
        chart.getLegend().setWordWrapEnabled(true);
        chart.setCenterText(row.student_id);
        chart.setContentDescription(description);
        chart.setTag("session-report-chart");
        body.addView(chart, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                Math.round(260 * getResources().getDisplayMetrics().density)));
    }

    private void pickReportStudent() {
        EditText input = new EditText(this); FeatureUi.input(input);
        input.setSingleLine(true); input.setHint(R.string.session_report_student_hint);
        input.setContentDescription(getString(R.string.session_report_student_hint));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(255)});
        input.setText(reportStudent);
        dialog = new AlertDialog.Builder(this).setTitle(R.string.session_report_student_hint).setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.session_confirm, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!allowed()) return;
            String value = input.getText().toString();
            if (!value.isEmpty() && (value.trim().isEmpty() || value.matches(".*[\\x00-\\x1f\\x7f].*"))) {
                input.setError(getString(R.string.session_validation)); input.requestFocus(); return;
            }
            reportStudent = value.isEmpty() ? null : value;
            reportPage = 1; dialog.dismiss(); load();
        }));
        dialog.show();
    }

    private void pickReportSession(int requestedPage) {
        if (dialog != null) dialog.dismiss();
        execute(repository.list(requestedPage), false, value -> {
            if (value.sessions == null || value.page != requestedPage || value.page_size != 20
                    || value.total < 0 || value.sessions.size() > 20 || value.sessions.size() > value.total)
                throw new IllegalArgumentException();
            java.util.HashSet<String> ids = new java.util.HashSet<>();
            for (AttendanceSessionRepository.Session row : value.sessions) {
                validate(row); if (!ids.add(row.session_id)) throw new IllegalArgumentException();
            }
            enable(body, true);
            LinearLayout choices = column();
            button(choices, getString(R.string.session_report_all_sessions), () -> {
                reportSession = null; reportSessionTitle = null; reportPage = 1; dialog.dismiss(); load();
            });
            text(choices, getString(R.string.session_page, requestedPage, value.total));
            for (AttendanceSessionRepository.Session row : value.sessions)
                button(choices, row.title + " · " + displayTime(row.starts_at) + " · " + label(row.state), () -> {
                    reportSession = row.session_id; reportSessionTitle = row.title;
                    reportPage = 1; dialog.dismiss(); load();
                });
            if (requestedPage > 1) button(choices, getString(R.string.session_previous), () -> pickReportSession(requestedPage - 1));
            if ((long) requestedPage * value.page_size < value.total)
                button(choices, getString(R.string.session_next), () -> pickReportSession(requestedPage + 1));
            ScrollView scroll = new ScrollView(this); scroll.addView(choices);
            dialog = new AlertDialog.Builder(this).setTitle(R.string.session_report_choose_session)
                    .setView(scroll).setNegativeButton(android.R.string.cancel, null).create();
            dialog.show();
        });
    }

    private void pickReportDate(boolean lower) {
        Calendar initial = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        String value = lower ? reportFrom : reportTo;
        if (value != null) {
            String[] parts = value.split("-");
            initial.set(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) - 1, Integer.parseInt(parts[2]));
        }
        picker = new DatePickerDialog(this, (view, year, month, day) -> {
            String chosen = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day);
            String from = lower ? chosen : reportFrom, to = lower ? reportTo : chosen;
            if (from != null && to != null && from.compareTo(to) > 0) {
                message.setText(R.string.session_report_invalid_dates); return;
            }
            reportFrom = from; reportTo = to; reportPage = 1; load();
        }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH));
        picker.show();
    }

    private void chooseReportDestination() {
        if (needsReload || !reportMode || choosingReportDestination) return;
        try {
            choosingReportDestination = true;
            enable(body, false); refresh.setEnabled(false);
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/csv").putExtra(Intent.EXTRA_TITLE, "session-report.csv"), SAVE_REPORT);
        } catch (android.content.ActivityNotFoundException missing) {
            choosingReportDestination = false; enable(body, true); refresh.setEnabled(true);
            failed(R.string.session_report_export_failed);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == CHECK_SESSION_FACE) {
            String student = faceStudent;
            AttendanceSessionRepository.Session session = faceSession;
            faceStudent = null; faceSession = null;
            if (student == null || session == null || !allowed()) return;
            busy = false; refresh.setEnabled(true);
            if (result != RESULT_OK || data == null
                    || !data.getBooleanExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, false)
                    || !student.equals(data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID))
                    || data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH) != null
                    || !session.session_id.equals(selectedId)) {
                failed(R.string.session_face_cancelled); return;
            }
            if (!AttendanceContextGuard.require(this, subjectId)) return;
            execute(repository.face(session, student), true, value -> {
                if (value.result == null || !session.session_id.equals(value.result.session_id)
                        || !student.equals(value.result.student_id) || value.result.version < 1
                        || value.event == null || !"FACE".equals(value.event.after_method)
                        || !session.session_id.equals(value.event.session_id)
                        || !student.equals(value.event.student_id)) throw new IllegalArgumentException();
                load();
            });
            return;
        }
        if (request != SAVE_REPORT) return;
        // A recreated activity discards the old picker result rather than exporting another range.
        if (!choosingReportDestination) return;
        choosingReportDestination = false; enable(body, !needsReload); refresh.setEnabled(true);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (busy || !allowed() || needsReload || !reportMode) return;
        android.net.Uri destination = data.getData();
        execute(repository.exportReport(reportFrom, reportTo, reportStudent, reportSession), false, csv -> {
            exportBody = csv; busy = true; enable(body, false); refresh.setEnabled(false);
            message.setText(R.string.session_loading);
            exportWorker.execute(() -> {
                boolean success = false;
                try {
                    new SessionReportDocumentTransfer(getApplicationContext(), repository).copy(csv,
                            () -> getApplicationContext().getContentResolver().openOutputStream(destination, "wt"),
                            () -> !destroyed);
                    success = true;
                } catch (Exception ignored) {
                    success = false;
                    // Provider/network errors can include private paths. Show fixed text only.
                } finally {
                    exportBody = null; final boolean saved = success;
                    runOnUiThread(() -> {
                        if (!allowed()) return;
                        busy = false; refresh.setEnabled(true);
                        if (saved) { enable(body, true); message.setText(R.string.session_report_export_saved); }
                        else failed(R.string.session_report_export_failed);
                    });
                }
            });
        });
    }

    private void faceDialog(AttendanceSessionRepository.ResultRow row) {
        if (!AttendanceContextGuard.require(this, subjectId)) return;
        if (needsReload || selected == null || !"OPEN".equals(selected.state) || row.result != null) return;
        AttendanceSessionRepository.Session target = selected;
        DatabaseHelper db = DatabaseHelper.getInstance(this);
        if (!AccessPolicy.canEditStudent(db, subjectId, row.student_id)) {
            failed(R.string.session_denied); return;
        }
        if (!FaceReferenceGuard.hasReferenceFace(this, db, row.student_id)) {
            FaceReferenceGuard.showMissingReferenceDialog(this); return;
        }
        EditText password = new EditText(this); FeatureUi.input(password);
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setHint(R.string.session_face_password);
        dialog = new AlertDialog.Builder(this).setTitle(R.string.session_face_checkin)
                .setMessage(R.string.session_face_notice).setView(password)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.session_confirm, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (busy || !allowed() || needsReload || selected != target) return;
            String secret = password.getText().toString(); password.setText("");
            busy = true; enable(body, false); refresh.setEnabled(false); dialog.dismiss();
            CheckinAuthentication.verify(this, db, row.student_id, secret, name -> {
                if (!allowed()) return;
                if (name == null || selected != target || needsReload
                        || !AccessPolicy.canEditStudent(db, subjectId, row.student_id)) {
                    busy = false; refresh.setEnabled(true); failed(R.string.session_face_cancelled); return;
                }
                try {
                String photo = null;
                try (android.database.Cursor cursor = db.getReadableDatabase().rawQuery(
                        "SELECT photo_path FROM students WHERE student_id = ?", new String[]{row.student_id})) {
                    if (cursor.moveToFirst()) photo = cursor.getString(0);
                }
                faceStudent = row.student_id; faceSession = target;
                Intent capture = new Intent(this, FaceCaptureActivity.class)
                        .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, row.student_id)
                        .putExtra(FaceCaptureActivity.EXTRA_EXISTING_PHOTO, photo)
                        .putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_CHECKIN)
                        .putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_STUDENTS)
                        .putExtra("subject_id", subjectId);
                startActivityForResult(capture, CHECK_SESSION_FACE);
                } catch (android.database.SQLException | android.content.ActivityNotFoundException failure) {
                    faceStudent = null; faceSession = null;
                    busy = false; refresh.setEnabled(true); failed(R.string.session_face_cancelled);
                }
            });
        }));
        dialog.show();
    }

    private void confirmState() {
        if (needsReload || selected == null) return;
        String target = "OPEN".equals(selected.state) ? "CLOSED" : "OPEN";
        dialog = new AlertDialog.Builder(this).setTitle(label(target))
                .setMessage(R.string.session_state_confirm).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.session_confirm, (d, which) -> {
                    if (busy || !allowed() || needsReload) return;
                    if ("OPEN".equals(target) && !AttendanceContextGuard.require(this, subjectId)) return;
                    execute(repository.state(selected, target), true, value -> {
                        validate(value.session);
                        if (!selectedId.equals(value.session.session_id)) throw new IllegalArgumentException();
                        load();
                    });
                }).show();
    }

    private void createDialog() {
        if (needsReload) return;
        LinearLayout form = column();
        EditText title = new EditText(this); FeatureUi.input(title); title.setHint(R.string.session_name);
        title.setSingleLine(true); title.setFilters(new InputFilter[]{new InputFilter.LengthFilter(200)});
        title.setSaveEnabled(false); title.setText(draftTitle); form.addView(title);
        title.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int f) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { draftTitle = s.toString(); }
            public void afterTextChanged(android.text.Editable e) { }
        });
        Button startButton = button(form, getString(R.string.session_start, local(start.getTime())), () -> {});
        Button endButton = button(form, getString(R.string.session_end, local(end.getTime())), () -> {});
        startButton.setOnClickListener(v -> pick(start, startButton, R.string.session_start));
        endButton.setOnClickListener(v -> pick(end, endButton, R.string.session_end));
        text(form, getString(R.string.session_time_zone, TimeZone.getDefault().getID()));
        dialog = new AlertDialog.Builder(this).setTitle(R.string.session_create).setView(scrollable(form))
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.session_create, null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            if (busy || !allowed() || needsReload) return;
            String name = title.getText().toString().trim();
            long duration = end.getTimeInMillis() - start.getTimeInMillis();
            if (name.isEmpty() || name.matches("(?s).*\\p{Cntrl}.*")) {
                title.setError(getString(R.string.session_name_invalid)); title.requestFocus(); return;
            }
            if (duration <= 0 || duration > 24L * 60 * 60 * 1000) {
                endButton.setError(getString(R.string.session_time_invalid)); endButton.requestFocus(); return;
            }
            AttendanceSessionRepository.Create body = new AttendanceSessionRepository.Create(name, wire(start), wire(end));
            dialog.dismiss();
            execute(repository.create(body), true, value -> {
                validate(value.session);
                if (!body.session_id.equals(value.session.session_id)) throw new IllegalArgumentException();
                draftTitle = ""; page = 1; selectedId = null; load();
            });
        })); dialog.show();
    }
    private void pick(Calendar value, Button label, int resource) {
        Calendar chosen = (Calendar) value.clone();
        picker = new DatePickerDialog(this, (date, year, month, day) -> {
            if (!allowed()) return;
            chosen.set(year, month, day);
            picker = new TimePickerDialog(this, (time, hour, minute) -> {
                if (!allowed()) return;
                chosen.set(Calendar.HOUR_OF_DAY, hour); chosen.set(Calendar.MINUTE, minute);
                value.setTimeInMillis(chosen.getTimeInMillis()); label.setText(getString(resource, local(value.getTime())));
            }, chosen.get(Calendar.HOUR_OF_DAY), chosen.get(Calendar.MINUTE), true);
            picker.show();
        }, chosen.get(Calendar.YEAR), chosen.get(Calendar.MONTH), chosen.get(Calendar.DAY_OF_MONTH));
        picker.show();
    }
    private void correctionDialog(AttendanceSessionRepository.ResultRow row) {
        if (needsReload) return;
        LinearLayout form = column(); text(form, row.student_id + " · " + label(row.status));
        text(form, getString(R.string.session_manual_notice));
        Spinner status = new Spinner(this); FeatureUi.spinner(status);
        status.setContentDescription(getString(R.string.session_correct));
        String[] labels = new String[STATUSES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = label(STATUSES[i]);
        ArrayAdapter<String> statusChoices = new ArrayAdapter<>(this, R.layout.item_instructor_selected, labels);
        statusChoices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        status.setAdapter(statusChoices);
        for (int i = 0; i < STATUSES.length; i++) if (STATUSES[i].equals(row.status)) status.setSelection(i);
        form.addView(status);
        EditText reason = new EditText(this); FeatureUi.input(reason); reason.setHint(R.string.session_reason); reason.setSaveEnabled(false);
        reason.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        reason.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)}); form.addView(reason);
        dialog = new AlertDialog.Builder(this).setTitle(R.string.session_correct).setView(scrollable(form))
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.session_confirm, null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
            if (busy || !allowed() || needsReload) return;
            String explanation = reason.getText().toString().trim();
            if (explanation.isEmpty() || explanation.matches("(?s).*[\\p{Cntrl}&&[^\\n\\t]].*")) {
                reason.setError(getString(R.string.session_reason_required)); reason.requestFocus(); return;
            }
            dialog.dismiss();
            execute(repository.correct(selected, row, STATUSES[status.getSelectedItemPosition()], explanation), true, value -> {
                if (value.result == null || value.event == null || !row.student_id.equals(value.result.student_id)
                        || !selectedId.equals(value.result.session_id)) throw new IllegalArgumentException();
                loadResults();
            });
        })); dialog.show();
    }
    private ScrollView scrollable(LinearLayout content) {
        ScrollView scroll = new ScrollView(this);
        int padding = FeatureUi.dp(this, 16);
        content.setPadding(padding, padding, padding, padding);
        scroll.setFillViewport(true);
        scroll.addView(content);
        return scroll;
    }

    private void history(AttendanceSessionRepository.ResultRow row) {
        execute(repository.history(selected, row.student_id), false, value -> {
            if (value.history == null) throw new IllegalArgumentException();
            StringBuilder history = new StringBuilder();
            for (AttendanceSessionRepository.Event event : value.history) {
                if (event == null || !row.student_id.equals(event.student_id)) throw new IllegalArgumentException();
                history.append(displayTime(event.occurred_at)).append("\n")
                        .append(label(event.before_status)).append(" â†’ ").append(label(event.after_status))
                        .append(" · ").append(label(event.after_method)).append("\n")
                        .append(getString(R.string.session_actor, event.actor_id)).append("\n")
                        .append(event.reason).append("\n\n");
            }
            render();
            ScrollView scroll = new ScrollView(this); LinearLayout content = column(); scroll.addView(content);
            text(content, history.length() == 0 ? getString(R.string.session_history_empty) : history.toString());
            dialog = new AlertDialog.Builder(this).setTitle(R.string.session_history).setView(scroll)
                    .setPositiveButton(android.R.string.ok, null).show();
        });
    }
    private String label(String code) {
        if (code == null) return getString(R.string.session_unrecorded);
        switch (code) {
            case "DRAFT": return getString(R.string.session_draft);
            case "OPEN": return getString(R.string.session_open_state);
            case "CLOSED": return getString(R.string.session_closed);
            case "ON_TIME": return getString(R.string.session_on_time);
            case "LATE": return getString(R.string.session_late);
            case "ABSENT": return getString(R.string.session_absent);
            case "EXCUSED": return getString(R.string.session_excused);
            case "MANUAL": return getString(R.string.session_manual);
            case "FACE": return getString(R.string.session_face);
            case "IRIS": return getString(R.string.session_iris);
            default: return getString(R.string.session_unrecorded);
        }
    }
    private String local(Date time) { return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(time); }
    private String wire(Calendar time) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC")); return format.format(time.getTime());
    }
    private String displayTime(String wire) {
        if (wire == null) return "";
        // Backend emits UTC with optional fractional seconds; read the seconds portion in UTC.
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC")); format.setLenient(false);
        Date date = format.parse(wire, new ParsePosition(0)); return date == null ? wire : local(date);
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("report_mode", reportMode); state.putInt("report_page", reportPage);
        state.putString("report_from", reportFrom); state.putString("report_to", reportTo);
        state.putString("report_student", reportStudent); state.putString("report_session", reportSession);
        state.putString("report_session_title", reportSessionTitle);
        state.putString("roster_query", rosterQuery); state.putInt("roster_status", rosterStatus);
        state.putInt("roster_order", rosterOrder); state.putInt("roster_page", rosterPage);
        state.putInt("page", page); state.putString("selected", selectedId); state.putString("title", draftTitle);
        state.putLong("start", start.getTimeInMillis()); state.putLong("end", end.getTimeInMillis());
        super.onSaveInstanceState(state);
    }
    @Override protected void onResume() {
        super.onResume(); if (repository != null && allowed() && !teacherReport)
            contextMonitor = new AttendanceContextGuard.Monitor(this, subjectId);
    }
    @Override protected void onPause() {
        if (contextMonitor != null) { contextMonitor.close(); contextMonitor = null; }
        super.onPause();
    }
    @Override protected void onDestroy() {
        destroyed = true; requestGeneration++; if (pending != null) pending.cancel();
        okhttp3.ResponseBody response = exportBody; if (response != null) response.close(); exportWorker.shutdownNow();
        if (dialog != null) dialog.dismiss(); if (picker != null) picker.dismiss(); super.onDestroy();
    }
}
