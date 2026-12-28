package com.iritech.irissample;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.List;
import okhttp3.Call;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class FaceReviewRobolectricTest {
    public static class Preview extends FaceReviewActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_StudentDetail);
            super.onCreate(state);
        }

        @Override void load() {
            try {
                review.items = new JSONArray()
                        .put(row("S1", "Nguyễn Minh An", true))
                        .put(row("S2", "Trần Thị Hoa", false));
            } catch (JSONException e) {
                throw new AssertionError(e);
            }
        }

        private static JSONObject row(String id, String name, boolean reference) throws JSONException {
            return new JSONObject().put("student_id", id).put("request_id", "r-" + id)
                    .put("full_name", name).put("has_reference_photo", reference);
        }

        @Override Call loadPhoto(String path, TermApi.Photo callback) {
            callback.done(avatar(path.contains("r-S2"), false), null);
            return null;
        }

        @Override void loadReference(String student, TermApi.Photo callback) {
            callback.done(avatar(false, true), null);
        }

        // Abstract samples only, with no real photographs in the artifacts.
        private static Bitmap avatar(boolean second, boolean reference) {
            Bitmap bitmap = Bitmap.createBitmap(180, 220, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            canvas.drawColor(reference ? 0xffdeeafa : second ? 0xffede6fa : 0xffd4f2e9);
            paint.setColor(reference ? 0xff355d81 : second ? 0xff68499a : 0xff14766c);
            canvas.drawCircle(90, 83, 40, paint);
            canvas.drawRoundRect(16, 136, 164, 266, 64, 64, paint);
            return bitmap;
        }
    }

    private Context context;
    private AndroidSyncPrefs prefs;
    private ActivityController<Preview> controller;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        clear();
        prefs = new AndroidSyncPrefs(context);
        AuthorizedTestSession.start(context);
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.createSubject("C1", "Cơ sở dữ liệu", null,
                db.getAdminIdByEmail(AccessPolicy.email()), null) > 0);
        prefs.setServerUrl("http://127.0.0.1:1/");
        prefs.setServerMode(true);
        prefs.setAuthToken("fixture");
    }

    @After public void clear() {
        if (controller != null) controller.destroy();
        StudentSession.clear();
        AccessPolicy.clearSession(context);
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
    }

    private Preview launch() {
        Intent intent = TermApi.intent(context, "C1", false).setClass(context, Preview.class);
        controller = Robolectric.buildActivity(Preview.class, intent).create();
        return controller.get();
    }

    private static void collect(View view, List<CheckBox> choices, List<Button> decisions) {
        if (view instanceof CheckBox) choices.add((CheckBox) view);
        else if (view instanceof Button) {
            String label = ((Button) view).getText().toString();
            if ("Duyệt".equals(label) || "Từ chối".equals(label)) decisions.add((Button) view);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), choices, decisions);
        }
    }

    @Test public void neitherDecisionEnabledWithoutExplicitSelection() throws Exception {
        Preview activity = launch();
        assertFalse(activity.isFinishing());
        List<CheckBox> choices = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        collect(activity.findViewById(android.R.id.content), choices, buttons);
        assertEquals(2, choices.size());
        assertEquals(2, buttons.size());
        for (CheckBox choice : choices) assertFalse(choice.isChecked());
        for (Button button : buttons) assertFalse(button.isEnabled());
        choices.get(1).performClick();
        assertTrue(activity.review.selected.contains("r-S2"));
        assertFalse(choices.get(0).isChecked());
        JSONObject approve = activity.review.decision(true);
        assertEquals(1, approve.getJSONArray("approve").length());
        assertEquals("r-S2", approve.getJSONArray("approve").getString(0));
        assertEquals(0, approve.getJSONArray("reject").length());
        JSONObject reject = activity.review.decision(false);
        assertEquals(0, reject.getJSONArray("approve").length());
        assertEquals("r-S2", reject.getJSONArray("reject").getString(0));
        for (Button button : buttons) assertTrue(button.isEnabled());
        choices.get(1).performClick();
        for (Button button : buttons) assertFalse(button.isEnabled());
    }

    @Test public void localModeBlocksReview() {
        prefs.setServerMode(false);
        assertTrue(launch().isFinishing());
    }

    @Test public void studentSessionCannotOpenReview() {
        clear();
        prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:1/");
        com.iritech.irissample.auth.StudentIdentity student = new com.iritech.irissample.auth.StudentIdentity();
        student.accountId = "A1";
        student.studentId = "S1";
        student.email = "student@example.invalid";
        student.fullName = "Nguyễn Minh An";
        student.role = "STUDENT";
        StudentSession.login(context, student, "fixture", "fixture", () -> true);
        assertTrue(launch().isFinishing());
    }

    @Test public void resultExplainsFailuresWithoutEchoingUnknownCodes() throws Exception {
        JSONObject data = new JSONObject().put("approved", new JSONArray().put("S1"))
                .put("rejected", new JSONArray()).put("failed", new JSONArray()
                        .put(new JSONObject().put("student_id", "S2").put("reason", "FACE_DUPLICATE"))
                        .put(new JSONObject().put("student_id", "S3").put("reason", "PRIVATE_DETAIL"))
                        .put(new JSONObject().put("student_id", "S4").put("reason", JSONObject.NULL)));
        String message = FaceReviewActivity.result(data);
        assertTrue(message.contains("Đã duyệt 1"));
        assertTrue(message.contains("S2"));
        assertTrue(message.contains("người khác"));
        assertTrue(message.contains("S3"));
        assertTrue(message.contains("S4"));
        assertFalse(message.contains("PRIVATE_DETAIL"));
        assertFalse(message.contains("null"));
        assertTrue(FaceReviewActivity.reason("FACE_ALREADY_REGISTERED").contains("giữ nguyên"));
        assertTrue(FaceReviewActivity.reason("BLURRY").contains("mờ"));
        assertTrue(TermApi.message("FACE_SERVICE_ERROR").contains("tạm thời"));
    }
}
