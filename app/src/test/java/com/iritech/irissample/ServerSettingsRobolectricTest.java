package com.iritech.irissample;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.TextView;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ServerSettingsRobolectricTest {
    private AndroidSyncPrefs prefs;

    @Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        try {
            androidx.work.WorkManager.initialize(context, new androidx.work.Configuration.Builder().build());
        } catch (IllegalStateException alreadyInitialized) { /* dùng chung giữa các test */ }
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        DatabaseHelper.getInstance(context)
                .insertSuperAdmin("s@example.test", "test-only-password", "Quản trị", "", "", "", null, "");
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false);
        prefs.setServerUrl("");
        prefs.clearAuthSession();
    }

    @Test public void defaultServerIsSuggestedWithoutChangingModeOrReplacingManualChoice() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        String origin = "https://hkdn-team.thuyytien4325.workers.dev/";
        org.junit.Assert.assertFalse(prefs.isServerMode());
        org.junit.Assert.assertFalse(prefs.hasConfiguredServer());
        assertEquals(origin, prefs.getServerUrl());
        prefs.setServerMode(true);
        assertEquals(origin, ((TextView) settings().findViewById(R.id.editServerUrl)).getText().toString());
        assertEquals("Đang dùng máy chủ hkdn-team.thuyytien4325.workers.dev", source());
        prefs.setServerUrl("https://custom.example.invalid/");
        org.junit.Assert.assertTrue(prefs.hasConfiguredServer());
        assertEquals("https://custom.example.invalid/", new AndroidSyncPrefs(context).getServerUrl());
    }

    @Test public void showsOnlyWhatTheChosenModeCanUse() {
        Activity local = settings();
        assertEquals(View.GONE, visibility(local, R.id.sectionServer));
        assertEquals(View.GONE, visibility(local, R.id.sectionSync));

        prefs.setServerMode(true);
        Activity server = settings();
        assertEquals(View.VISIBLE, visibility(server, R.id.sectionServer));
        assertEquals(View.GONE, visibility(server, R.id.sectionSync));

        prefs.setAuthToken("test-only");
        assertEquals(View.VISIBLE, visibility(settings(), R.id.sectionSync));
    }

    @Test public void choosingLocalHidesServerParts() {
        prefs.setServerMode(true);
        prefs.setAuthToken("test-only");
        Activity screen = settings();
        screen.findViewById(R.id.radioStandalone).performClick();
        assertEquals(View.GONE, visibility(screen, R.id.sectionServer));
        assertEquals(View.GONE, visibility(screen, R.id.sectionSync));
    }

    @Test public void loginSaysWhereItSignsIn() {
        assertEquals("Đang dùng: dữ liệu trên máy này", source());
        prefs.setServerMode(true);
        assertEquals("Chưa nhập địa chỉ máy chủ", source());
        prefs.setServerUrl("http://192.0.2.10:5000/");
        assertEquals("Đang dùng máy chủ 192.0.2.10:5000", source());
    }

    private Activity settings() {
        return Robolectric.buildActivity(ServerSettingsActivity.class).setup().get();
    }

    private int visibility(Activity activity, int id) {
        return activity.findViewById(id).getVisibility();
    }

    private String source() {
        Activity login = Robolectric.buildActivity(LoginActivity.class).setup().get();
        return ((TextView) login.findViewById(R.id.textDataSource)).getText().toString();
    }
}
