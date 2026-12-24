package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

/** Opt in with a disposable, empty report_subject on a QA server. Never sends mail. */
public class ReportRecipientDeviceTest {
    @Test public void csvRecipientsSurviveReopeningAndSelectionSyncs() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        String subject = args.getString("report_subject");
        Assume.assumeTrue(subject != null && args.containsKey("server_url"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".qa"));
        StudentPhotoSyncDeviceTest.login(context, args);
        assertTrue(SyncWorkScheduler.syncNow(context).isSuccess());
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        SyncApiFactory.initialize(context);
        var service = SyncApiFactory.createService(prefs);
        var before = service.listEmailRecipients(subject, 500, 0).execute();
        assertEquals(200, before.code());
        assertEquals("Use an empty QA subject", 0, before.body().get("total").getAsInt());
        File csv = File.createTempFile("qa-recipients", ".csv", context.getCacheDir());
        String data = "email,recipient_name\nfirst@example.invalid,An\nsecond@example.invalid,Bình\nFIRST@example.invalid,An\n";
        try (FileOutputStream stream = new FileOutputStream(csv)) {
            stream.write(data.getBytes(StandardCharsets.UTF_8));
        }
        Intent intent = new Intent(context, AttendanceManagementActivity.class)
                .putExtra("subject_id", subject).putExtra("USER_EMAIL", AccessPolicy.email());
        try (ActivityScenario<AttendanceManagementActivity> screen = ActivityScenario.launch(intent)) {
            awaitCount(screen, 0);
            screen.onActivity(activity -> {
                activity.onOptionsItemSelected(new androidx.appcompat.view.menu.MenuBuilder(activity)
                        .add(0, R.id.action_report_email, 0, ""));
                activity.onActivityResult(AttendanceManagementActivity.REQUEST_CODE_IMPORT_EMAIL_CSV,
                        Activity.RESULT_OK, new Intent().setData(Uri.fromFile(csv)));
            });
            awaitCount(screen, 2);
            screen.recreate();
            awaitCount(screen, 2);
            screen.onActivity(activity -> activity.findViewById(R.id.checkBoxSelectAll).performClick());
            awaitCount(screen, 2);
            var rows = service.listEmailRecipients(subject, 500, 0).execute().body().getAsJsonArray("items");
            assertEquals(2, rows.size());
            for (var row : rows) assertFalse(row.getAsJsonObject().get("is_selected").getAsBoolean());
        } finally {
            csv.delete();
            var rows = service.listEmailRecipients(subject, 500, 0).execute().body().getAsJsonArray("items");
            for (var element : rows) {
                var row = element.getAsJsonObject();
                String address = row.get("email_address").getAsString();
                if (address.equals("first@example.invalid") || address.equals("second@example.invalid"))
                    assertEquals(204, service.deleteEmailRecipient(subject, row.get("email_id").getAsInt()).execute().code());
            }
        }
    }

    private void awaitCount(ActivityScenario<AttendanceManagementActivity> screen, int count) {
        AtomicBoolean ready = new AtomicBoolean();
        long deadline = SystemClock.elapsedRealtime() + 30000;
        do {
            screen.onActivity(activity -> {
                RecyclerView list = activity.findViewById(R.id.recyclerEmailList);
                ready.set(activity.findViewById(R.id.btnSendEmail).isEnabled()
                        && list.getAdapter().getItemCount() == count);
            });
            if (ready.get()) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("Timed out waiting for " + count + " saved recipients");
    }
}
