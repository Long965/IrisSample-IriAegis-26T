package com.iritech.irissample;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.EditText;
import android.text.InputType;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.tabs.TabLayout;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Own-data only. Never reads the shared staff SQLite cache or an Intent student identifier. */
public class StudentSelfActivity extends AppCompatActivity {
    private StudentSession session;
    private StudentSelfApi api;
    private LinearLayout content;
    private View loading;
    private Call<?> pending;
    private HomeSearchPanel homeSearch;
    private int tab, requestGeneration;
    private final int[] pageOffsets = new int[5];
    private EditText contactEmail, contactPhone;
    private String draftEmail, draftPhone;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        session = StudentSession.current(this);
        if (session == null) { requireLogin(); return; }
        setContentView(R.layout.activity_student_self);
        content = findViewById(R.id.studentSelfContent);
        if (getResources().getBoolean(R.bool.show_session_tools)) {
            findViewById(R.id.openStudentQr).setVisibility(android.view.View.VISIBLE);
            findViewById(R.id.openStudentExceptions).setVisibility(android.view.View.VISIBLE);
            findViewById(R.id.openStudentQr).setOnClickListener(v -> {
                if (StudentSession.current(this) == session) startActivity(new Intent(this, StudentQrActivity.class));
            });

            findViewById(R.id.openStudentExceptions).setOnClickListener(v->{if(StudentSession.current(this)==session)startActivity(CrossDeviceActivity.studentIntent(this));});
        }
        loading = findViewById(R.id.studentSelfLoading);
        api = createApi(session);
        homeSearch = new HomeSearchPanel(this, findViewById(R.id.inlineResults), state, api, true);
        if (state != null) {
            for (int i = 1; i < pageOffsets.length; i++) pageOffsets[i] = Math.max(0, state.getInt("offset_" + i, 0));
            draftEmail = state.getString("contact_email"); draftPhone = state.getString("contact_phone");
        }
        findViewById(R.id.studentSelfLogout).setOnClickListener(v -> { StudentSession.clear(); requireLogin(); });
        TabLayout tabs = findViewById(R.id.studentSelfTabs);
        for (int label : new int[] { R.string.student_self_profile, R.string.student_self_courses,
                R.string.student_self_legacy_history, R.string.student_self_sessions })
            tabs.addTab(tabs.newTab().setText(label));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            public void onTabSelected(TabLayout.Tab selected) { tab = selected.getPosition() == 3 ? 4 : selected.getPosition(); load(pageOffsets[tab]); }
            public void onTabUnselected(TabLayout.Tab selected) { }
            public void onTabReselected(TabLayout.Tab selected) { load(pageOffsets[tab]); }
        });
        tab = Math.max(0, Math.min(4, state == null ? getIntent().getIntExtra("initial_tab", 0)
                : state.getInt("tab", 0)));
        if (tab == 3) tab = 0;
        if (tab != 0) tabs.getTabAt(tab == 4 ? 3 : tab).select(); else load(pageOffsets[tab]);
    }

    protected StudentSelfApi createApi(StudentSession session) {
        return new Retrofit.Builder().baseUrl(session.server).client(session.client)
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentSelfApi.class);
    }

    @Override protected void onResume() {
        super.onResume();
        if (homeSearch != null) homeSearch.resume();
        if (session != null && StudentSession.current(this) != session) requireLogin();
    }

    private void load(int offset) {
        if (StudentSession.current(this) != session) { requireLogin(); return; }
        pageOffsets[tab] = offset;
        if (pending != null) pending.cancel();
        int generation = ++requestGeneration;
        contactEmail = null; contactPhone = null;
        if (tab != 0) { draftEmail = null; draftPhone = null; }
        content.removeAllViews(); loading.setVisibility(android.view.View.VISIBLE);
        if (tab == 0) {
            Call<StudentSelfApi.ProfileResponse> call = api.profile(); pending = call;
            call.enqueue(callback(generation, offset, body -> {
                if (body == null || body.student == null || !session.studentId.equals(body.student.student_id))
                    throw new IllegalStateException();
                StudentSelfApi.Profile p = body.student;
                FeatureUi.heading(FeatureUi.text(content, value(p.full_name)));
                line(getString(R.string.student_self_id, value(p.student_id)));
                line(getString(R.string.student_self_login_email, value(p.login_email)) + "\n"
                        + getString(R.string.student_self_email, value(p.email)) + "\n"
                        + getString(R.string.student_self_phone, value(p.phone)));
                button(R.string.student_self_edit_contact, () -> editContact(p));
                if (draftEmail != null) editContact(p);
            }));
        } else if (tab == 1) {
            Call<StudentSelfApi.CoursePage> call = api.courses(offset); pending = call;
            call.enqueue(callback(generation, offset, page -> {
                if (page == null || page.items == null) throw new IllegalStateException();
                if (page.items.isEmpty()) line(getString(R.string.student_self_empty));
                for (StudentSelfApi.Course c : page.items) {
                    line(value(c.subject_id) + " · " + value(c.subject_name) + "\n"
                            + getString(R.string.student_self_schedule, value(c.time_slot)) + "\n"
                            + value(c.semester_start_date) + " – " + value(c.semester_end_date));
                }
                pages(offset, page.limit, page.has_more);
            }));
        } else if (tab == 4) {
            Call<StudentSelfApi.SessionPage> call = api.sessions(offset); pending = call;
            call.enqueue(callback(generation, offset, page -> {
                if (page == null || !session.studentId.equals(page.student_id) || page.items == null
                        || page.summary == null || !session.studentId.equals(page.summary.student_id)
                        || !"FIRST_OPEN_ROSTER_ALL_STATUSES".equals(page.denominator)
                        || page.summary.counts == null) throw new IllegalStateException();
                StudentSelfApi.Summary summary = page.summary;
                long countTotal = 0;
                for (String status : new String[] {"ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"}) {
                    Integer count = summary.counts.get(status);
                    if (count == null || count < 0) throw new IllegalStateException();
                    countTotal += count;
                }
                if (countTotal != summary.eligible_sessions
                        || summary.present_sessions != (long) summary.counts.get("ON_TIME") + summary.counts.get("LATE")
                        || (countTotal == 0 ? summary.present_percent != null
                        : summary.present_percent == null || Double.isNaN(summary.present_percent)
                        || Math.abs(summary.present_percent - 100.0 * summary.present_sessions / countTotal) > 0.011))
                    throw new IllegalStateException();
                line(getString(R.string.student_self_session_summary, summary.present_sessions,
                        summary.eligible_sessions, summary.present_percent == null ? "\u2014"
                                : String.format(java.util.Locale.getDefault(), "%.2f%%", summary.present_percent)));
                StringBuilder counts = new StringBuilder();
                for (String status : new String[] {"ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"}) {
                    if (counts.length() > 0) counts.append("\n");
                    counts.append(sessionStatus(status)).append(": ").append(summary.counts.get(status));
                }
                line(counts.toString());
                line(getString(R.string.student_self_denominator));
                if (page.items.isEmpty()) line(getString(R.string.student_self_empty));
                for (StudentSelfApi.SessionRow row : page.items) {
                    line(value(row.subject_id) + " \u00b7 " + value(row.subject_name) + "\n" + value(row.title)
                            + "\n" + value(row.starts_at) + " \u00b7 " + value(row.ends_at)
                            + "\n" + sessionStatus(row.status) + " \u00b7 " + value(row.method));
                }
                pages(offset, page.limit, page.has_more);
            }));
        } else {
            Call<StudentSelfApi.HistoryPage> call = api.history(offset); pending = call;
            call.enqueue(callback(generation, offset, page -> {
                if (page == null || page.items == null) throw new IllegalStateException();
                FeatureUi.heading(FeatureUi.text(content, getString(R.string.student_self_history)));
                if (page.items.isEmpty()) line(getString(R.string.self_empty_history));
                for (StudentSelfApi.History h : page.items) {
                    line(getString(R.string.self_history_entry, value(h.subject_id),
                            value(h.checkin_date), value(h.checkin_time)));
                }
                pages(offset, page.limit, page.has_more);
            }));
        }
    }

    private String sessionStatus(String status) {
        if ("ON_TIME".equals(status)) return getString(R.string.student_self_on_time);
        if ("LATE".equals(status)) return getString(R.string.student_self_late);
        if ("ABSENT".equals(status)) return getString(R.string.student_self_absent);
        if ("EXCUSED".equals(status)) return getString(R.string.student_self_excused);
        if ("UNRECORDED".equals(status)) return getString(R.string.student_self_unrecorded);
        throw new IllegalStateException();
    }

    private void editContact(StudentSelfApi.Profile profile) {
        content.removeAllViews();
        line(getString(R.string.student_self_contact_help));
        TextView emailLabel = new TextView(this); emailLabel.setText(R.string.student_self_contact_email);
        emailLabel.setLabelFor(R.id.studentContactEmail); FeatureUi.label(emailLabel); content.addView(emailLabel);
        contactEmail = new EditText(this); contactEmail.setId(R.id.studentContactEmail);
        contactEmail.setSingleLine(true);
        contactEmail.setHint(R.string.student_self_contact_email);
        contactEmail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        contactEmail.setText(draftEmail == null ? profile.email : draftEmail); FeatureUi.input(contactEmail); content.addView(contactEmail);
        TextView phoneLabel = new TextView(this); phoneLabel.setText(R.string.student_self_contact_phone);
        phoneLabel.setLabelFor(R.id.studentContactPhone); FeatureUi.label(phoneLabel); content.addView(phoneLabel);
        contactPhone = new EditText(this); contactPhone.setId(R.id.studentContactPhone);
        contactPhone.setSingleLine(true);
        contactPhone.setHint(R.string.student_self_contact_phone); contactPhone.setInputType(InputType.TYPE_CLASS_PHONE);
        contactPhone.setText(draftPhone == null ? profile.phone : draftPhone); FeatureUi.input(contactPhone); content.addView(contactPhone);
        TextView result = new TextView(this); FeatureUi.status(result); content.addView(result);
        Button save = FeatureUi.button(content, getString(R.string.student_self_save_contact)); FeatureUi.primary(save);
        save.setOnClickListener(v -> {
            if (!currentRequest(requestGeneration)) return;
            String email = contactEmail.getText().toString().trim();
            String phone = contactPhone.getText().toString().trim();
            if (email.length() > 255 || phone.length() > 50
                    || (!email.isEmpty() && !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches())) {
                result.setText(R.string.student_self_contact_invalid); return;
            }
            if (pending != null) pending.cancel();
            int generation = ++requestGeneration;
            save.setEnabled(false); contactEmail.setEnabled(false); contactPhone.setEnabled(false);
            result.setText(R.string.student_self_contact_saving);
            Call<StudentSelfApi.ProfileResponse> call = api.updateContact(new StudentSelfApi.Contact(email, phone));
            pending = call;
            call.enqueue(new Callback<StudentSelfApi.ProfileResponse>() {
                private void failure(int code) {
                    if (!currentRequest(generation)) return;
                    if (code == 401 || code == 403) { StudentSession.clear(); requireLogin(); return; }
                    save.setEnabled(true); contactEmail.setEnabled(true); contactPhone.setEnabled(true);
                    result.setText(R.string.student_self_contact_failed);
                }
                public void onResponse(Call<StudentSelfApi.ProfileResponse> request,
                                       Response<StudentSelfApi.ProfileResponse> response) {
                    if (!currentRequest(generation)) return;
                    StudentSelfApi.ProfileResponse body = response.body();
                    if (!response.isSuccessful() || body == null || body.student == null
                            || !session.studentId.equals(body.student.student_id)) { failure(response.code()); return; }
                    draftEmail = null; draftPhone = null; load(0);
                }
                public void onFailure(Call<StudentSelfApi.ProfileResponse> request, Throwable ignored) { failure(0); }
            });
        });
        button(android.R.string.cancel, () -> { draftEmail = null; draftPhone = null; load(0); });
    }

    private boolean currentRequest(int generation) {
        if (isFinishing() || isDestroyed() || generation != requestGeneration) return false;
        if (StudentSession.current(this) != session) { requireLogin(); return false; }
        return true;
    }

    private interface Render<T> { void show(T body); }
    private <T> Callback<T> callback(int generation, int offset, Render<T> render) {
        return new Callback<T>() {
            private boolean current() {
                return currentRequest(generation);
            }
            public void onResponse(Call<T> call, Response<T> response) {
                if (!current()) return;
                loading.setVisibility(View.GONE);
                if (response.code() == 401 || response.code() == 403) {
                    StudentSession.clear(); requireLogin(); return;
                }
                if (!response.isSuccessful()) { error(offset); return; }
                try { render.show(response.body()); } catch (RuntimeException invalidResponse) { error(offset); }
            }
            public void onFailure(Call<T> call, Throwable ignored) {
                if (current()) { loading.setVisibility(View.GONE); error(offset); }
            }
        };
    }
    private void error(int offset) {
        content.removeAllViews(); line(getString(R.string.student_self_error));
        button(R.string.student_self_retry, () -> load(offset));
    }
    private void pages(int offset, int limit, boolean more) {
        if (offset > 0) button(R.string.student_self_previous, () -> load(Math.max(0, offset - Math.max(1, limit))));
        if (more && limit > 0) button(R.string.student_self_next, () -> load(offset + limit));
    }
    private void line(String text) {
        FeatureUi.text(content, value(text));
    }
    private void button(int label, Runnable action) {
        Button button = FeatureUi.button(content, getString(label)); button.setOnClickListener(v -> action.run());
    }
    private static String value(String text) { return text == null || text.trim().isEmpty() ? "—" : text; }
    private void requireLogin() {
        startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)); finish();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        if (tab == 0 && contactEmail != null && contactPhone != null) {
            state.putString("contact_email", contactEmail.getText().toString());
            state.putString("contact_phone", contactPhone.getText().toString());
        }
        for (int i = 1; i < pageOffsets.length; i++) state.putInt("offset_" + i, pageOffsets[i]);
        if (homeSearch != null) homeSearch.save(state);
        state.putInt("tab", tab); super.onSaveInstanceState(state);
    }
    @Override protected void onPause() {
        if (homeSearch != null) homeSearch.pause();
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (homeSearch != null) homeSearch.permission(code, results);
    }

    @Override protected void onDestroy() {
        if (homeSearch != null) homeSearch.close();
        requestGeneration++; if (pending != null) pending.cancel(); super.onDestroy();
    }
}
