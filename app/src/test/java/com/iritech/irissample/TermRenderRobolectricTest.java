package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.app.AppCompatDelegate;

import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TermRenderRobolectricTest {
    @After public void cleanup() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        AccessPolicy.signOut();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
    }

    @Test public void light() throws Exception { render(false); }
    @Test public void dark() throws Exception { render(true); }

    private void render(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w320dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        AppCompatDelegate.setDefaultNightMode(night ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        Context app = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        app.deleteDatabase("attendance.db");
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(app);
        prefs.setServerMode(false);
        AuthorizedTestSession.start(app);
        DatabaseHelper db = DatabaseHelper.getInstance(app);
        assertTrue(db.createSubject("C1", "Cơ sở dữ liệu", null, db.getAdminIdByEmail(AccessPolicy.email()), null) > 0);
        prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:1/");
        prefs.setAuthToken("fixture");
        Class<ClassAccountsRobolectricTest.Screen> screen = ClassAccountsRobolectricTest.Screen.class;
        try (org.robolectric.android.controller.ActivityController<ClassAccountsRobolectricTest.Screen> accounts =
                     Robolectric.buildActivity(screen, TermApi.intent(app, "C1", true).setClass(app, screen)).create()) {
            assertFalse(accounts.get().isFinishing());
            JSONObject row = new JSONObject().put("student_id", "S1").put("full_name", "Sinh viên 1")
                    .put("email", "s1@example.invalid").put("problem", JSONObject.NULL);
            JSONArray missing = new JSONArray().put(row)
                    .put(new JSONObject().put("student_id", "S2").put("full_name", "Sinh viên 2").put("problem", "NO_EMAIL"))
                    .put(new JSONObject().put("student_id", "S3").put("full_name", "Sinh viên 3").put("problem", "EMAIL_TAKEN"));
            accounts.get().render(new JSONObject().put("total", 30).put("with_account", 27).put("missing", missing), false);
            save(accounts.get(), night, "tao-tai-khoan");
            accounts.get().render(new JSONObject().put("created", new JSONArray().put(row.put("temporary_password", "••••••••••")))
                    .put("skipped", new JSONArray()), true);
            save(accounts.get(), night, "ket-qua");
        }
        Class<FaceReviewRobolectricTest.Preview> preview = FaceReviewRobolectricTest.Preview.class;
        try (org.robolectric.android.controller.ActivityController<FaceReviewRobolectricTest.Preview> review =
                     Robolectric.buildActivity(preview, TermApi.intent(app, "C1", false).setClass(app, preview)).create()) {
            assertFalse(review.get().isFinishing());
            save(review.get(), night, "duyet-khuon-mat");
        }
    }

    static void save(Activity activity, boolean night, String name) throws Exception {
        View screen = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        int width = FeatureUi.dp(activity, 320), height = FeatureUi.dp(activity, 800);
        screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        screen.layout(0, 0, width, height);
        screen.getViewTreeObserver().dispatchOnPreDraw();
        File folder = new File("../artifacts/phase1/huong-a/dau-ky-" + (night ? "toi" : "sang"));
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream output = new FileOutputStream(new File(folder, name + ".png"))) {
            screen.draw(new Canvas(bitmap));
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            bitmap.recycle();
        }
    }
}
