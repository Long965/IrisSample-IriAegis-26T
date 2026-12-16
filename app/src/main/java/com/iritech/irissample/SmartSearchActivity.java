package com.iritech.irissample;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Explicit read-only destinations. Model output must never become an arbitrary Intent. */
public class SmartSearchActivity extends AppCompatActivity {
    protected StudentSelfApi createStudentApi(StudentSession session) {
        return new Retrofit.Builder().baseUrl(session.server).client(session.client)
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentSelfApi.class);
    }
    static Intent intent(android.content.Context context) {
        Bundle identity = ExistingStudentEnrollmentRepository.identity(context);
        identity.putString("search_role", DatabaseHelper.getInstance(context).getAdminRole(AccessPolicy.email()));
        return new Intent(context, SmartSearchActivity.class).putExtra("search_identity", identity);
    }


    // Retain the original Activity contract for existing callers. Home hosts the same controls inline.
    private HomeSearchPanel panel;
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        StudentSession session = StudentSession.current(this);
        panel = new HomeSearchPanel(this, FeatureUi.screen(this, getString(R.string.search_title)),
                saved, session == null ? null : createStudentApi(session), false);
    }
    @Override protected void onResume() { super.onResume(); panel.resume(); }
    @Override protected void onPause() { panel.pause(); super.onPause(); }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        panel.permission(code, results);
    }
    @Override protected void onSaveInstanceState(Bundle out) { panel.save(out); super.onSaveInstanceState(out); }
    @Override protected void onDestroy() { panel.close(); super.onDestroy(); }
}

final class HomeSearchPanel {
    private final AppCompatActivity host;
    private final StudentSelfApi studentApi;
    private final boolean inline;
    private final LinearLayout content;
    private final androidx.activity.OnBackPressedCallback dismiss =
            new androidx.activity.OnBackPressedCallback(false) {
                @Override public void handleOnBackPressed() { clear(); }
            };
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<SmartSearchEngine.Entry> entries = new ArrayList<>();
    private StudentSession student;
    private SmartSearchRepository repository;
    private Bundle identity;
    private String role;
    private EditText query;
    private LinearLayout results;
    private LinearLayout assistantReply;
    private final AssistantIntentModel intentModel = new AssistantIntentModel();
    private int assistantGeneration;
    private TextView status;
    private Button retry, moreCourses;
    private Call<StudentSelfApi.CoursePage> pending;
    private int generation, queryGeneration, courseOffset, shown = 20;
    private boolean loading;
    private Runnable searchTask;
    private AssistantVoiceInput voice;
    private int voiceQueryVersion;
    private boolean foreground, voiceRequested;
    private android.widget.ImageButton mic;
    private static final int MICROPHONE=92;
    private String microphoneRequestText;

    HomeSearchPanel(AppCompatActivity activity, LinearLayout container, Bundle saved, StudentSelfApi api, boolean embedded) {
        host = activity;
        content = container;
        inline = embedded;
        studentApi = api;
        student = StudentSession.current(host);
        if (student == null) {
            identity = inline ? SmartSearchActivity.intent(host).getBundleExtra("search_identity")
                    : saved == null ? host.getIntent().getBundleExtra("search_identity")
                    : saved.getBundle("search_identity");
            if (identity == null) { host.finish(); return; }
            role = identity.getString("search_role");
            repository = new SmartSearchRepository(host, identity, role);
        }
        if (!current()) { host.finish(); return; }
        if (inline) {
            query = host.findViewById(R.id.smartSearchQuery);
            mic = host.findViewById(R.id.openVoiceSearch);
            host.getOnBackPressedDispatcher().addCallback(host, dismiss);
        } else {
            query = new EditText(host);
            query.setId(R.id.smartSearchQuery);
            query.setHint(R.string.search_hint);
            query.setSingleLine(true);
            query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(200)});
            FeatureUi.input(query);
            // Search field with the microphone beside it. Typing searches automatically.
            LinearLayout bar = new LinearLayout(host);
            bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
            bar.addView(query, new LinearLayout.LayoutParams(0, -2, 1));
            mic = new android.widget.ImageButton(host);
            mic.setImageResource(R.drawable.ic_mic);
            mic.setBackgroundResource(R.drawable.input_background);
            mic.setContentDescription(host.getString(R.string.voice_start));
            LinearLayout.LayoutParams micSize = new LinearLayout.LayoutParams(FeatureUi.dp(host, 56), FeatureUi.dp(host, 56));
            micSize.setMarginStart(FeatureUi.dp(host, 8));
            bar.addView(mic, micSize);
            LinearLayout.LayoutParams barSize = new LinearLayout.LayoutParams(-1, -2);
            barSize.bottomMargin = FeatureUi.dp(host, 8);
            content.addView(bar, barSize);
        }
        voice=new AssistantVoiceInput(host,new AssistantVoiceInput.Listener(){
            public boolean active(){return foreground&&current()&&voiceQueryVersion==queryGeneration;}
            public void state(int text){if(status!=null){showResults(true);status.setText(text);}}
            public void result(String text){if(!active())return;query.setText(text);status.setText(R.string.voice_review);}
        });
        mic.setOnClickListener(v->{
            if(!current())return;
            voiceQueryVersion=queryGeneration;
            microphoneRequestText=query.getText().toString();
            if(androidx.core.content.ContextCompat.checkSelfPermission(host,android.Manifest.permission.RECORD_AUDIO)
                    !=android.content.pm.PackageManager.PERMISSION_GRANTED)
                androidx.core.app.ActivityCompat.requestPermissions(host,new String[]{android.Manifest.permission.RECORD_AUDIO},MICROPHONE);
            else voice.start();
        });
        if (saved != null) query.setText(saved.getString("query", ""));
        voiceRequested = !inline && saved == null && host.getIntent().getBooleanExtra("start_voice", false);
        if (!inline && !voiceRequested && saved == null) {
            query.requestFocus();
            host.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        query.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            search();
            if (query.length() > 0 && !loading) assist();
            return true;
        });
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if(voice!=null)voice.cancel();
                showResults(s.length() > 0);
                queryGeneration++;
                assistantGeneration++;
                if (assistantReply != null) assistantReply.removeAllViews();
                shown = 20;
                if (searchTask != null) handler.removeCallbacks(searchTask);
                searchTask = HomeSearchPanel.this::search;
                handler.postDelayed(searchTask, 250);
            }
            public void afterTextChanged(Editable value) { }
        });
        status = FeatureUi.text(content, "");
        FeatureUi.status(status);
        assistantReply = new LinearLayout(host);
        assistantReply.setOrientation(LinearLayout.VERTICAL);
        content.addView(assistantReply);
        retry = FeatureUi.button(content, host.getString(R.string.search_retry));
        retry.setOnClickListener(v -> load(true));
        retry.setVisibility(android.view.View.GONE);
        if (student != null && !inline) FeatureUi.text(content, host.getString(R.string.search_student_scope));
        moreCourses = FeatureUi.button(content, host.getString(R.string.search_student_more));
        moreCourses.setVisibility(android.view.View.GONE);
        moreCourses.setOnClickListener(v -> load(false));
        results = new LinearLayout(host);
        results.setOrientation(LinearLayout.VERTICAL);
        content.addView(results);
        if (inline) showResults(query.length() > 0);
    }

    private void showResults(boolean show) {
        if (!inline) return;
        if (host instanceof StudentSelfActivity) host.findViewById(R.id.studentSearchScroll).setVisibility(
                show ? android.view.View.VISIBLE : android.view.View.GONE);
        content.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
        dismiss.setEnabled(show);
    }

    private boolean current() {
        return !host.isFinishing() && !host.isDestroyed() && (student != null
                ? StudentSession.current(host) == student : repository != null && repository.current());
    }

    private void functions() {
        addFunction("profile", R.string.search_profile, "ho so ca nhan thong tin tai khoan cua toi mo ho so cua toi");
        addFunction("courses", R.string.search_courses, "mon hoc lop hoc danh sach lop cua toi");
        addFunction("guide", R.string.search_guide, "huong dan xuat bao cao csv lam sao cach xuat bao cao");
        if (student != null) {
            addFunction("history", R.string.search_history, "lich su diem danh cua toi xem lich su diem danh");
            addFunction("results", R.string.search_results, "ket qua chuyen can thong ke buoi hoc cua toi");
        } else addFunction("students", R.string.search_students, "danh sach sinh vien quan ly sinh vien");
    }

    private void addFunction(String id, int label, String keywords) {
        entries.add(new SmartSearchEngine.Entry(SmartSearchEngine.Kind.FUNCTION, id,
                host.getString(label), host.getString(R.string.search_function), keywords));
    }

    private void load(boolean reset) {
        if (!current()) { expired(); return; }
        if (pending != null) pending.cancel();
        int request = ++generation;
        queryGeneration++;
        loading = true;
        status.setText(R.string.search_loading);
        retry.setVisibility(android.view.View.GONE);
        moreCourses.setEnabled(false);
        results.removeAllViews();
        assistantGeneration++;
        assistantReply.removeAllViews();
        if (reset) { entries.clear(); functions(); courseOffset = 0; moreCourses.setVisibility(android.view.View.GONE); }
        if (student == null) {
            worker.execute(() -> {
                try {
                    List<SmartSearchEngine.Entry> rows = repository.load();
                    handler.post(() -> {
                        if (request != generation || !current()) return;
                        entries.addAll(rows); loaded();
                    });
                } catch (RuntimeException error) { handler.post(() -> failed(request)); }
            });
        } else {
            StudentSelfApi api = studentApi;
            pending = api.courses(courseOffset);
            pending.enqueue(new Callback<StudentSelfApi.CoursePage>() {
                public void onResponse(Call<StudentSelfApi.CoursePage> call, Response<StudentSelfApi.CoursePage> response) {
                    if (request != generation || !current()) return;
                    if (response.code() == 401 || response.code() == 403) { StudentSession.clear(); expired(); return; }
                    StudentSelfApi.CoursePage page = response.body();
                    if (!response.isSuccessful() || page == null || page.items == null
                            || page.has_more && (page.limit <= 0 || page.items.isEmpty())) { failed(request); return; }
                    for (StudentSelfApi.Course row : page.items) {
                        if (row == null || row.subject_id == null || row.subject_name == null) { failed(request); return; }
                    }
                    for (StudentSelfApi.Course row : page.items) {
                        boolean exists = false;
                        for (SmartSearchEngine.Entry entry : entries)
                            if (entry.kind == SmartSearchEngine.Kind.COURSE && entry.id.equals(row.subject_id)) exists = true;
                        if (!exists) entries.add(new SmartSearchEngine.Entry(SmartSearchEngine.Kind.COURSE,
                                row.subject_id, row.subject_name, host.getString(R.string.search_course_detail, row.subject_id)
                                + "\n" + (row.time_slot == null ? "" : row.time_slot)
                                + "\n" + (row.semester_start_date == null ? "" : row.semester_start_date)
                                + " – " + (row.semester_end_date == null ? "" : row.semester_end_date), ""));
                    }
                    courseOffset += Math.max(1, page.limit);
                    moreCourses.setVisibility(page.has_more ? android.view.View.VISIBLE : android.view.View.GONE);
                    loaded();
                }
                public void onFailure(Call<StudentSelfApi.CoursePage> call, Throwable ignored) { failed(request); }
            });
        }
    }

    private void loaded() {
        loading = false; moreCourses.setEnabled(true); search();
        // Opened from the home-screen microphone: listen once, after the data is ready.
        if (voiceRequested) { voiceRequested = false; mic.performClick(); }
    }
    private void failed(int request) {
        if (request != generation || host.isFinishing() || host.isDestroyed()) return;
        if (!current()) { expired(); return; }
        loading = false;
        status.setText(R.string.search_error);
        retry.setVisibility(android.view.View.VISIBLE);
        moreCourses.setEnabled(true);
    }

    private void search() {
        if (!current()) { expired(); return; }
        if (inline && query.getText().toString().trim().isEmpty()) {
            results.removeAllViews();
            status.setText("");
            return;
        }
        if (loading) return;
        if (inline && entries.isEmpty()) { load(true); return; }
        int request = ++queryGeneration;
        List<SmartSearchEngine.Entry> snapshot = new ArrayList<>(entries);
        String text = query.getText().toString();
        worker.execute(() -> {
            List<SmartSearchEngine.Match> matches = SmartSearchEngine.search(snapshot, text);
            handler.post(() -> {
                if (request != queryGeneration || !current()) return;
                results.removeAllViews();
                int count = Math.min(shown, matches.size());
                status.setText(matches.isEmpty() ? host.getString(R.string.search_empty)
                        : host.getString(R.string.search_count, count, matches.size()));
                for (int i = 0; i < count; i++) {
                    SmartSearchEngine.Entry entry = matches.get(i).entry;
                    if (entry.kind != SmartSearchEngine.Kind.FUNCTION) {
                        TextView detail = FeatureUi.text(results, entry.detail);
                        FeatureUi.label(detail);
                    }
                    Button open = FeatureUi.button(results, host.getString(R.string.search_open, entry.title));
                    open.setOnClickListener(v -> open(entry));
                }
                if (count < matches.size()) FeatureUi.button(results, host.getString(R.string.search_more))
                        .setOnClickListener(v -> { shown += 20; search(); });
            });
        });
    }

    private void assist() {
        if (!current()) { expired(); return; }
        String text = query.getText().toString();
        if (text.trim().isEmpty()) {
            assistantReply.removeAllViews();
            FeatureUi.text(assistantReply, host.getString(R.string.assistant_clarify)); return;
        }
        int request = ++assistantGeneration;
        assistantReply.removeAllViews();
        FeatureUi.text(assistantReply, host.getString(R.string.assistant_thinking));
        worker.execute(() -> {
            AssistantPlan plan = intentModel.interpret(text, student != null);
            handler.post(() -> {
                if (request != assistantGeneration || !current()) return;
                assistantReply.removeAllViews();
                if (!plan.valid(student != null) || "CLARIFY".equals(plan.action)) {
                    FeatureUi.text(assistantReply, host.getString(R.string.assistant_clarify)); return;
                }
                if("SCHEDULE".equals(plan.action)){
                    FeatureUi.button(assistantReply,host.getString(R.string.schedule_title)).setOnClickListener(v->{
                        if(current())host.startActivity(AssistantDestination.intent(host,plan,null,null,System.currentTimeMillis()));
                    });return;
                }
                if("INSIGHTS".equals(plan.action)||"PDF".equals(plan.action)||"REPORT".equals(plan.action)){
                    proposeCourse(plan);return;
                }
                String destination = "PROFILE".equals(plan.action) ? "profile"
                        : "COURSES".equals(plan.action) ? "courses"
                        : "STUDENTS".equals(plan.action) ? "students"
                        : "HISTORY".equals(plan.action) ? "history"
                        : "RESULTS".equals(plan.action) ? "results" : "guide";
                SmartSearchEngine.Entry target = null;
                for (SmartSearchEngine.Entry entry : entries)
                    if (entry.kind == SmartSearchEngine.Kind.FUNCTION && destination.equals(entry.id)) target = entry;
                if (target == null) {
                    FeatureUi.text(assistantReply, host.getString(R.string.assistant_clarify)); return;
                }
                SmartSearchEngine.Entry selected = target;
                String label = plan.query.isEmpty() ? selected.title
                        : host.getString(R.string.assistant_search_for, plan.query);
                FeatureUi.text(assistantReply, host.getString(R.string.assistant_proposal, label));
                FeatureUi.button(assistantReply, label).setOnClickListener(v -> {
                    if (!current()) { expired(); return; }
                    if (plan.query.isEmpty()) open(selected);
                    else {
                        query.setText(("COURSES".equals(plan.action) ? "tìm môn " : "tìm sinh viên ") + plan.query);
                        search();
                    }
                });
            });
        });
    }

    private void proposeCourse(AssistantPlan plan){
        if(!current()||student!=null)return;
        if (!host.getResources().getBoolean(R.bool.show_session_tools)
                && (!"PDF".equals(plan.action) || new com.iritech.irissample.sync.data.AndroidSyncPrefs(host).isServerMode())) {
            FeatureUi.text(assistantReply, host.getString(R.string.assistant_target_unavailable));
            return;
        }
        FeatureUi.text(assistantReply,host.getString(R.string.assistant_choose_course));
        if(!plan.time.isEmpty()){
            AssistantTimeRange range=AssistantTimeRange.resolve(plan.time,System.currentTimeMillis());
            FeatureUi.text(assistantReply,host.getString(R.string.assistant_range,range.from,range.to));
        }
        List<SmartSearchEngine.Entry> courses=new ArrayList<>();
        for(SmartSearchEngine.Entry row:entries)if(row.kind==SmartSearchEngine.Kind.COURSE)courses.add(row);
        List<SmartSearchEngine.Match> matches=SmartSearchEngine.search(courses,plan.query);
        // Empty search normally hides entities. An omitted course explicitly asks the user to choose.
        if(plan.query.isEmpty()){
            matches=new ArrayList<>();for(SmartSearchEngine.Entry row:courses)matches.add(new SmartSearchEngine.Match(row,1));
        }
        if(matches.isEmpty()){FeatureUi.text(assistantReply,host.getString(R.string.assistant_target_unavailable));return;}
        for(int i=0;i<Math.min(20,matches.size());i++){
            SmartSearchEngine.Entry course=matches.get(i).entry;
            FeatureUi.button(assistantReply,course.title+" · "+course.id).setOnClickListener(v->resolveStudents(plan,course));
        }
    }

    private void resolveStudents(AssistantPlan plan,SmartSearchEngine.Entry course){
        if(!current())return;
        int request=++assistantGeneration;
        List<SmartSearchEngine.Entry> snapshot=new ArrayList<>(entries);
        assistantReply.removeAllViews();FeatureUi.text(assistantReply,host.getString(R.string.assistant_thinking));
        worker.execute(()->{
            List<SmartSearchEngine.Entry> candidates=new ArrayList<>();boolean available=false;
            try{
                available=repository.visible(course)&&AccessPolicy.can(DatabaseHelper.getInstance(host),AccessPolicy.Action.ATTENDANCE,course.id)
                        &&("PDF".equals(plan.action)||new com.iritech.irissample.sync.data.AndroidSyncPrefs(host).isServerMode());
                if(available&&!plan.studentQuery.isEmpty()){
                    List<SmartSearchEngine.Entry> students=new ArrayList<>();
                    for(SmartSearchEngine.Entry row:snapshot)if(row.kind==SmartSearchEngine.Kind.STUDENT)students.add(row);
                    for(SmartSearchEngine.Match match:SmartSearchEngine.search(students,plan.studentQuery))
                        if(repository.enrolled(course.id,match.entry.id))candidates.add(match.entry);
                }
            }catch(RuntimeException ignored){available=false;}
            boolean permitted=available;
            handler.post(()->{
                if(request!=assistantGeneration||!current())return;
                assistantReply.removeAllViews();
                if(!permitted||!plan.studentQuery.isEmpty()&&candidates.isEmpty()){
                    FeatureUi.text(assistantReply,host.getString(R.string.assistant_target_unavailable));return;
                }
                if(plan.studentQuery.isEmpty()){openPlanned(plan,course,null);return;}
                FeatureUi.text(assistantReply,host.getString(R.string.assistant_choose_student));
                for(int i=0;i<Math.min(20,candidates.size());i++){
                    SmartSearchEngine.Entry row=candidates.get(i);
                    FeatureUi.button(assistantReply,row.title+" · "+row.id).setOnClickListener(v->openPlanned(plan,course,row));
                }
            });
        });
    }

    private void openPlanned(AssistantPlan plan,SmartSearchEngine.Entry course,SmartSearchEngine.Entry row){
        if(!current())return;
        // Destinations independently recheck assignment, filters and student membership.
        host.startActivity(AssistantDestination.intent(host,plan,course.id,row==null?null:row.id,System.currentTimeMillis()));
    }

    private void open(SmartSearchEngine.Entry entry) {
        if (!current()) { expired(); return; }
        if (student == null && !repository.visible(entry)) {
            Toast.makeText(host, R.string.search_unavailable, Toast.LENGTH_LONG).show(); load(true); return;
        }
        if (entry.kind == SmartSearchEngine.Kind.FUNCTION && "guide".equals(entry.id)) {
            new androidx.appcompat.app.AlertDialog.Builder(host).setTitle(R.string.search_guide)
                    .setMessage(R.string.search_guide_text).setPositiveButton(android.R.string.ok, null).show(); return;
        }
        if (student != null) {
            if (entry.kind == SmartSearchEngine.Kind.COURSE) {
                new androidx.appcompat.app.AlertDialog.Builder(host).setTitle(entry.title)
                        .setMessage(entry.detail).setPositiveButton(android.R.string.ok, null).show();
                return;
            }
            int tab = entry.kind == SmartSearchEngine.Kind.COURSE ? 1 : "profile".equals(entry.id) ? 0
                    : "courses".equals(entry.id) ? 1 : "history".equals(entry.id) ? 2 : 4;
            host.startActivity(new Intent(host, StudentSelfActivity.class).putExtra("initial_tab", tab));
            return;
        }
        if (entry.kind == SmartSearchEngine.Kind.STUDENT) { StudentDetailActivity.open(host, entry.id); return; }
        Intent intent;
        if (entry.kind == SmartSearchEngine.Kind.COURSE) {
            intent = new Intent(host, StudentListActivity.class).putExtra("subject_id", entry.id);
        } else if ("profile".equals(entry.id)) {
            intent = new Intent(host, ProfileActivity.class).putExtra(ProfileActivity.IDENTITY, identity);
        } else {
            intent = new Intent(host, "courses".equals(entry.id) ? SubjectListActivity.class : StudentListActivity.class);
        }
        intent.putExtra("USER_EMAIL", AccessPolicy.email());
        host.startActivity(intent);
    }

    private void expired() {
        if (results != null) results.removeAllViews();
        Toast.makeText(host, R.string.search_stale, Toast.LENGTH_LONG).show(); host.finish();
    }

    void clear() {
        if (!inline || query == null) return;
        if (query.length() > 0) query.setText("");
        showResults(false);
        query.clearFocus();
        host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(query.getWindowToken(), 0);
    }

    void resume() {
        foreground=true;
        if (query == null) return;
        if (!current()) { expired(); return; }
        if (!inline || query.length() > 0) load(true);
        else entries.clear();
    }

    void pause(){foreground=false;if(voice!=null)voice.cancel();}
    void permission(int code, int[] results){
        if(code==MICROPHONE&&current()){
            if(results.length>0&&results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED){
                String expected=microphoneRequestText;microphoneRequestText=null;
                // Permission UI may pause/resume and reload the Activity before this posted callback.
                handler.post(()->{if(foreground&&current()&&expected!=null&&expected.equals(query.getText().toString())){
                    voiceQueryVersion=queryGeneration;voice.start();
                }});
            }else {microphoneRequestText=null;showResults(true);status.setText(R.string.voice_permission);}
        }
    }

    void save(Bundle out) {
        if (query != null) out.putString("query", query.getText().toString());
        if (identity != null) out.putBundle("search_identity", identity);

    }

    void close() {
        if(voice!=null)voice.cancel();
        generation++; queryGeneration++; assistantGeneration++;
        handler.removeCallbacksAndMessages(null);
        if (pending != null) pending.cancel();
        worker.shutdownNow();
        dismiss.remove();
    }
}
