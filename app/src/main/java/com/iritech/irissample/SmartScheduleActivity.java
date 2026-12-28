package com.iritech.irissample;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import android.app.AlertDialog;
import android.view.View;

public class SmartScheduleActivity extends AppCompatActivity {
    private SmartScheduleRepository repository;
    private SchedulePanel panel;
    private TextView status;
    static Intent intent(Context c){return new Intent(c,SmartScheduleActivity.class).putExtra("identity",ExistingStudentEnrollmentRepository.identity(c));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        Bundle identity=getIntent().getBundleExtra("identity");
        String expected=getIntent().getStringExtra("reminder_scope");
        if(identity==null&&expected!=null&&expected.equals(SmartScheduleReminders.scope(this))&&AccessPolicy.email()==null){
            startActivity(new Intent(this,LoginActivity.class));finish();return;
        }
        if(identity==null&&expected!=null&&expected.equals(SmartScheduleReminders.scope(this))&&AccessPolicy.email()!=null)
            identity=ExistingStudentEnrollmentRepository.identity(this);
        if(identity==null){finish();return;}
        repository=new SmartScheduleRepository(this,identity);
        if(!repository.authorized()){finish();return;}
        LinearLayout content = QuickPanel.open(this, R.string.quick_schedule);
        getLayoutInflater().inflate(R.layout.view_schedule_reminders, content, true);
        androidx.appcompat.widget.SwitchCompat speak = findViewById(R.id.switchSpeakName);
        speak.setChecked(NameSpeaker.enabled(this));
        speak.setOnCheckedChangeListener((button, enabled) -> NameSpeaker.setEnabled(this, enabled));
        status = QuickPanel.line(content, getString(R.string.schedule_blocked));
        findViewById(R.id.switchSchedule).setOnClickListener(v -> toggleScheduleReminders());
        findViewById(R.id.scheduleLeadRow).setOnClickListener(v -> chooseReminderLead());
        QuickPanel.line(content, getString(R.string.quick_period));
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        content.addView(rows);
        panel = new SchedulePanel(rows, true, this::startActivity);
        showScheduleReminders();
    }

    private static final int REQUEST_SCHEDULE_NOTIFICATIONS = 71;

    private void showScheduleReminders() {
        if (!repository.authorized()) { finish(); return; }
        String scope = SmartScheduleReminders.scope(this);
        findViewById(R.id.switchSchedule).setEnabled(scope != null);
        boolean on = SmartScheduleReminders.enabled(this, scope);
        status.setVisibility(on && !SmartScheduleReminders.notificationsAllowed(this) ? View.VISIBLE : View.GONE);
        ((androidx.appcompat.widget.SwitchCompat) findViewById(R.id.switchSchedule)).setChecked(on);
        View row = findViewById(R.id.scheduleLeadRow);
        row.setEnabled(scope != null);
        row.setAlpha(scope != null ? 1f : 0.55f);
        ((TextView) findViewById(R.id.scheduleLeadValue)).setText(
                getString(R.string.schedule_lead_value, SmartScheduleReminders.lead(this)));
    }

    private void chooseReminderLead() {
        if (!repository.authorized() || SmartScheduleReminders.scope(this) == null) return;
        int[] choices = SmartScheduleReminders.LEAD_CHOICES;
        String[] labels = new String[choices.length];
        int current = SmartScheduleReminders.lead(this), checked = 0;
        for (int i = 0; i < choices.length; i++) {
            labels[i] = choices[i] == 60 ? getString(R.string.schedule_lead_hour)
                    : getString(R.string.schedule_lead_choice, choices[i]);
            if (choices[i] == current) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.schedule_lead_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (!repository.authorized() || SmartScheduleReminders.scope(this) == null) return;
                    SmartScheduleReminders.setLead(this, choices[which]);
                    showScheduleReminders();
                    AppNotice.makeText(this, getString(R.string.schedule_lead_saved, choices[which]), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void toggleScheduleReminders() {
        boolean on = ((androidx.appcompat.widget.SwitchCompat) findViewById(R.id.switchSchedule)).isChecked();
        if (!repository.authorized() || SmartScheduleReminders.scope(this) == null) {
            showScheduleReminders();
            return;
        }
        if (on && android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            showScheduleReminders(); // stays off until the permission is granted
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_SCHEDULE_NOTIFICATIONS);
            return;
        }
        SmartScheduleReminders.enable(this, on);
        showScheduleReminders();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != REQUEST_SCHEDULE_NOTIFICATIONS || repository == null || !repository.authorized()) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                && SmartScheduleReminders.scope(this) != null) {
            SmartScheduleReminders.enable(this, true);
        } else {
            AppNotice.makeText(this, R.string.schedule_blocked, Toast.LENGTH_LONG).show();
        }
        showScheduleReminders();
    }

    @Override protected void onResume(){super.onResume();if(repository==null||!repository.authorized()){finish();return;}showScheduleReminders();panel.start();SmartScheduleReminders.refresh(this);}
    @Override protected void onPause(){if(panel!=null)panel.stop();super.onPause();}
    @Override protected void onDestroy(){if(panel!=null)panel.close();super.onDestroy();}
}
