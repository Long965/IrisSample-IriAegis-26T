package com.iritech.irissample;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.lifecycle.ViewModelProvider;
import androidx.work.Configuration;
import androidx.work.WorkManager;
import com.google.mlkit.common.sdkinternal.MlKitContext;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ErrorCollector;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowAlertDialog;

/** Bổ sung ảnh biểu mẫu và hộp thoại CSV cho IrisDesignRobolectricTest. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class InnerFormsRenderRobolectricTest {
    private static final File ROOT = new File("../artifacts/phase1/huong-a");
    private static final String SUPER = "iris.super@example.invalid";
    private static final String TEACHER = "iris.teacher@example.invalid";
    private static final String SUBJECT = "INT3120";
    @Rule public final ErrorCollector failures = new ErrorCollector();
    private final List<String> findings = new ArrayList<>();
    private Context context;
    private int previousMode;
    private File folder;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        previousMode = AppCompatDelegate.getDefaultNightMode();
        resetData();
        MlKitContext.initializeIfNeeded(context);
        try {
            WorkManager.getInstance(context);
        } catch (IllegalStateException missing) {
            WorkManager.initialize(context, new Configuration.Builder().build());
        }
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false);
        prefs.setServerUrl("");
        prefs.clearAuthSession();
        context.getSharedPreferences("demo_data", 0).edit().putBoolean("seeded", true).commit();
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "Trần Minh", "", "", "", null, "", "GV01"));
        String teacherId = db.getAdminIdByEmail(TEACHER);
        assertNotNull(teacherId);
        assertTrue(db.createSubject(SUBJECT, "Lập trình thiết bị di động",
                "Thứ 2 - 07:30 đến 09:30", teacherId, teacherId) != -1);
        AccessPolicy.signIn(TEACHER);
    }

    private void resetData() {
        AccessPolicy.signOut();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    @After public void tearDown() {
        resetData();
        AppCompatDelegate.setDefaultNightMode(previousMode);
    }

    @Test public void innerFormsLight() throws Exception { render(false); }
    @Test public void innerFormsNight() throws Exception { render(true); }

    private void render(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w360dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        IrisApplication.setDarkModeEnabled(context, night);
        String mode = night ? "toi" : "sang";
        folder = new File(ROOT, "ben-trong-" + mode);
        Files.createDirectories(folder.toPath());
        try {
            shot("10-ho-so-toi", ProfileActivity.class, entry(), null);
            shot("11-cau-hinh-may-chu", ServerSettingsActivity.class, entry(), null);
            shot("13-nhap-csv-sv", ImportCsvActivity.class, entry().putExtra("subject_id", SUBJECT), (activity, request) -> {
                activity.onActivityResult(request, Activity.RESULT_OK, csv("students",
                        "student_id,full_name\nSV101,Sinh viên mẫu\n"));
                awaitPreview(new ViewModelProvider(activity).get(CsvImportViewModel.class).worker);
            });
            shot("14-nhap-csv-mon", SubjectCsvImportActivity.class, entry(), (activity, request) -> {
                activity.onActivityResult(request, Activity.RESULT_OK, csv("subjects",
                        "subject_id,subject_name\nNEW01,Môn học mẫu\n"));
                awaitPreview(new ViewModelProvider(activity).get(SubjectCsvImportViewModel.class).worker);
            });
            shot("15-mau-csv", CsvTemplateActivity.class, entry().putExtra("subject_id", SUBJECT), null);

            AccessPolicy.signIn(SUPER);
            shot("21-ct-giang-vien", AdminDetailActivity.class, entry()
                    .putExtra("SUPER_ADMIN_EMAIL", SUPER).putExtra("TARGET_ADMIN_EMAIL", TEACHER), null);
            shot("25-nhap-csv-gv", TeacherCsvImportActivity.class, entry(), (activity, request) -> {
                activity.onActivityResult(request, Activity.RESULT_OK, csv("teachers",
                        "email,full_name,password\nnew@example.invalid,Giảng viên mẫu,synthetic-secret\n"));
                awaitPreview(new ViewModelProvider(activity).get(TeacherCsvImportViewModel.class).worker);
            });
        } finally {
            Files.write(new File(ROOT, "loi-them-" + mode + ".txt").toPath(), findings, StandardCharsets.UTF_8);
        }
    }

    private Intent entry() { return new Intent().putExtra("USER_EMAIL", AccessPolicy.email()); }

    private Intent csv(String name, String rows) {
        Uri uri = Uri.parse("content://render.example.invalid/" + name + ".csv");
        Shadows.shadowOf(context.getContentResolver()).registerInputStream(uri,
                new ByteArrayInputStream(rows.getBytes(StandardCharsets.UTF_8)));
        return new Intent().setData(uri);
    }

    // Mỗi ViewModel đọc CSV trên một executor đơn luồng rồi gửi kết quả về LiveData.
    private static void awaitPreview(ExecutorService worker) throws Exception {
        worker.submit(() -> {}).get(20, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private interface PickerResult<T> { void deliver(T activity, int requestCode) throws Exception; }

    private <T extends Activity> void shot(String name, Class<T> type, Intent intent,
                                           PickerResult<T> picker) {
        AlertDialog previous = ShadowAlertDialog.getLatestAlertDialog();
        try (ActivityController<T> controller = Robolectric.buildActivity(type, intent.setClass(context, type))) {
            controller.setup();
            T activity = controller.get();
            assertFalse(name, activity.isFinishing());
            if (picker != null) {
                ShadowActivity.IntentForResult request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
                assertNotNull(name + " thiếu trình chọn CSV", request);
                assertEquals(name, Intent.ACTION_OPEN_DOCUMENT, request.intent.getAction());
                picker.deliver(activity, request.requestCode);
            }
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            assertFalse(name, activity.isFinishing() || activity.isDestroyed());
            boolean dialogOnly = picker != null || activity instanceof CsvTemplateActivity;
            View screen;
            if (dialogOnly) {
                AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
                assertNotNull(name, dialog);
                assertNotSame(name, previous, dialog);
                assertTrue(name, dialog.isShowing());
                int label = picker == null ? R.string.csv_template_save : R.string.csv_preview_confirm;
                Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                assertNotNull(name, positive);
                assertEquals(name, activity.getString(label), positive.getText().toString());
                screen = dialog.getWindow().getDecorView();
            } else {
                ViewGroup content = activity.findViewById(android.R.id.content);
                screen = content.getChildAt(0);
                assertNotNull(name, screen);
            }
            capture(name, screen, dialogOnly);
            assertFalse(name, activity.isFinishing() || activity.isDestroyed());
        } catch (Exception | AssertionError failure) {
            findings.add(name + ": không chụp được (" + failure.getClass().getSimpleName() + ")");
            failures.addError(new AssertionError(name, failure));
        }
    }

    private void capture(String name, View screen, boolean dialog) throws IOException {
        float density = screen.getResources().getDisplayMetrics().density;
        int width = Math.round(360 * density);
        int height = Math.round(1500 * density);
        int spec = dialog ? View.MeasureSpec.AT_MOST : View.MeasureSpec.EXACTLY;
        for (int pass = 0; pass < 2; pass++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            screen.measure(View.MeasureSpec.makeMeasureSpec(width, spec),
                    View.MeasureSpec.makeMeasureSpec(height, spec));
            screen.layout(0, 0, screen.getMeasuredWidth(), screen.getMeasuredHeight());
        }
        assertTrue(name, screen.isShown() && screen.getWidth() > 0 && screen.getHeight() > 0);
        Bitmap bitmap = Bitmap.createBitmap(screen.getWidth(), screen.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(screen.getContext().getColor(R.color.home_bg));
            screen.draw(canvas);
            try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
                assertTrue(name, bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
            }
        } finally {
            bitmap.recycle();
        }
        inspect(name, screen);
    }

    private void inspect(String name, View view) {
        if (view.getVisibility() != View.VISIBLE || view.getWidth() == 0) return;
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            Layout lines = text.getLayout();
            if (lines != null && text.length() > 0) {
                String where = name + " / " + resource(view) + " / \""
                        + text.getText().toString().replace('\n', ' ') + "\"";
                if (text instanceof Button && lines.getLineCount() > 1)
                    findings.add(where + ": nút xuống " + lines.getLineCount() + " dòng");
                if (lines.getHeight() + text.getCompoundPaddingTop() + text.getCompoundPaddingBottom()
                        > text.getHeight() + 2)
                    findings.add(where + ": chữ bị cắt theo chiều cao");
                for (int i = 0; i < lines.getLineCount(); i++) {
                    if (lines.getEllipsisCount(i) > 0) {
                        findings.add(where + ": bị rút gọn bằng dấu ba chấm");
                        break;
                    }
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) inspect(name, group.getChildAt(i));
        }
    }

    private static String resource(View view) {
        if (view.getId() <= 0) return view.getClass().getSimpleName();
        try { return view.getResources().getResourceEntryName(view.getId()); }
        catch (Resources.NotFoundException generated) { return "?"; }
    }
}
