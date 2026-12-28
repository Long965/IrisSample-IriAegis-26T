package com.iritech.irissample;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.lifecycle.ViewModelProvider;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class StudentFaceRobolectricTest {
    private Context app;
    private AndroidSyncPrefs prefs;
    private int mode;

    public static class Screen extends StudentSelfActivity {
        @Override protected void onCreate(Bundle bundle) {
            setTheme(R.style.AppTheme_StudentDetail);
            super.onCreate(bundle);
        }
        @Override void refreshFace(StudentFaceModel model) {
            model.apply(false, 200, "{\"registered\":false,\"pending\":false}");
        }
    }

    @Before public void setup() {
        mode = AppCompatDelegate.getDefaultNightMode();
        app = RuntimeEnvironment.getApplication();
        StudentSession.clear();
        AccessPolicy.clearSession(app);
        prefs = new AndroidSyncPrefs(app);
        prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:1/");
        StudentIdentity identity = new StudentIdentity();
        identity.role = "STUDENT";
        identity.accountId = "A1";
        identity.studentId = "S1";
        identity.email = "student@example.invalid";
        identity.fullName = "Nguyễn Minh An";
        StudentSession.login(app, identity, "fixture", "fixture", () -> true);
    }

    @After public void cleanup() {
        StudentSession.clear();
        app.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    @Test public void onlyLoggedInStudentMayCaptureOnceAndMustPassLiveness() {
        StudentFaceModel model = new StudentFaceModel();
        model.attach(StudentSession.current(app));
        model.apply(false, 200, "{\"registered\":false,\"pending\":false}");
        Intent capture = model.capture(app);
        assertNotNull(capture);
        assertTrue(capture.getBooleanExtra(FaceCaptureActivity.EXTRA_REQUIRE_LIVENESS, false));
        assertEquals(FaceCaptureActivity.MODE_FACE_REQUEST, capture.getStringExtra(FaceCaptureActivity.EXTRA_MODE));
        assertNull(model.capture(app));
        Intent failed = new Intent().putExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, true)
                .putExtra(FaceCaptureActivity.RESULT_FACE_JPEG, new byte[]{1})
                .putExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING, new float[512]);
        model.captured(app, Activity.RESULT_OK, failed);
        assertFalse(failed.hasExtra(FaceCaptureActivity.RESULT_FACE_JPEG));
        assertFalse(failed.hasExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING));
        assertEquals(StudentFaceModel.State.MISSING, model.state.getValue());
        assertTrue(model.error.contains("chụp lại"));
        prefs.setServerMode(false);
        assertNull(model.capture(app));
    }

    @Test public void errorsAreSpecificAndRegisteredCannotBeReplaced() {
        StudentFaceModel model = new StudentFaceModel();
        model.attach(StudentSession.current(app));
        model.apply(true, 429, "{}");
        assertTrue(model.error.contains("giới hạn gửi ảnh"));
        assertFalse(model.error.contains("5 yêu cầu"));
        assertTrue(StudentFaceModel.message("FACE_ALREADY_REGISTERED").contains("giảng viên"));
        model.apply(false, 200, "{\"registered\":true,\"pending\":false}");
        assertNull(model.capture(app));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void light() throws Exception { render(false); }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void dark() throws Exception { render(true); }

    private void render(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w320dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        AppCompatDelegate.setDefaultNightMode(night ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        Bundle saved = new Bundle();
        saved.putInt("page", 2);
        ActivityController<Screen> controller = Robolectric.buildActivity(Screen.class)
                .create(saved).start().resume();
        try {
            Screen screen = controller.get();
            screen.onActivityResult(203, StudentFaceModel.OPEN_FACE, null);
            View row = screen.findViewById(android.R.id.content).findViewWithTag("student-face");
            assertNotNull(row);
            TextView hint = row.findViewById(R.id.studentRowHint);
            assertEquals("Chưa đăng ký", hint.getText().toString());
            TermRenderRobolectricTest.save(screen, night, "sinh-vien");
            StudentFaceModel model = new ViewModelProvider(screen).get(StudentFaceModel.class);
            model.apply(true, 202, "{\"pending\":true}");
            assertEquals("Chờ giảng viên duyệt", hint.getText().toString());
            TermRenderRobolectricTest.save(screen, night, "cho-duyet");
            model.apply(false, 200, "{\"registered\":true,\"pending\":false}");
            assertEquals("Đã đăng ký", hint.getText().toString());
            assertFalse(row.isClickable());
        } finally {
            controller.pause().stop().destroy();
        }
    }
}
