package com.iritech.irissample;

import com.iritech.irissample.face.FaceModelConfig;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Looper;
import android.widget.EditText;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.*;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.lang.reflect.Field;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Real form/file/Room rollback; native inference is outside this test's boundary. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LocalRegistrationRollbackRobolectricTest {
    public static class FormActivity extends AddStudentActivity {
        @Override void initializeLocalPhotoTools() { }
    }
    private Context context;
    private android.content.SharedPreferences modelPrefs;
    private String previousModel;
    private DatabaseHelper helper;
    private final ExecutorService databaseWorker = Executors.newSingleThreadExecutor();
    private File oldPhoto;
    private float[] legacy, mbf;
    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        // This suite seeds and asserts the legacy MBF column, not the separate R50 gallery.
        modelPrefs = context.getSharedPreferences("face_model_config", Context.MODE_PRIVATE);
        previousModel = modelPrefs.getString("active_512_model", null);
        FaceModelConfig.setActiveModel(context, FaceModelConfig.MODEL_MBF);
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context); prefs.setServerMode(false); prefs.clearAuthSession();
        helper = DatabaseHelper.getInstance(context);
        helper.getWritableDatabase().execSQL("INSERT INTO admin(admin_id,email,role,full_name) VALUES('A','rollback@example.test','SUPER_ADMIN','QA')");
        AccessPolicy.signIn("rollback@example.test");
        Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        try {
            String staged = FacePhotoFiles.stage(context, "students", bitmap);
            oldPhoto = new File(FacePhotoFiles.prepareCommit(context, "students", staged)); FacePhotoFiles.deleteTemp(staged);
        } finally { bitmap.recycle(); }
        legacy = new float[192]; legacy[0] = 1; mbf = new float[512]; mbf[7] = 1;
        databaseWorker.submit(() -> FaceRepository.getInstance(context).saveStudent(
                new StudentEntity("S1", "Original", "", "", oldPhoto.getPath(), "", legacy, mbf), null, false, true)).get(20, TimeUnit.SECONDS);
    }
    @After public void cleanup() throws Exception {
        try {
            databaseWorker.shutdown(); assertTrue(databaseWorker.awaitTermination(20, TimeUnit.SECONDS));
            AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
            if (oldPhoto != null) oldPhoto.delete();
        } finally {
            if (modelPrefs != null) modelPrefs.edit().putString("active_512_model", previousModel).apply();
        }
    }
    private void field(Object activity, String name, Object value) throws Exception {
        Field f = AddStudentActivity.class.getDeclaredField(name); f.setAccessible(true); f.set(activity, value);
    }
    private void drain(AddStudentActivity activity) throws Exception {
        Field f = AddStudentActivity.class.getDeclaredField("worker"); f.setAccessible(true);
        ((ExecutorService) f.get(activity)).submit(() -> {}).get(20, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private StudentEntity stored() throws Exception {
        return databaseWorker.submit(() -> FaceRepository.getInstance(context).students().getById("S1")).get(20, TimeUnit.SECONDS);
    }
    @Test public void failedPhotoUpdateRollsBackDatabaseAndNewFileThenOfflineRetrySucceeds() throws Exception {
        helper.getWritableDatabase().execSQL("CREATE TRIGGER tv6_fail_update BEFORE UPDATE ON students "
                + "WHEN NEW.full_name='Fail Update' BEGIN SELECT RAISE(ABORT,'TV6 rollback fixture'); END");
        Intent intent = new Intent().putExtra("student_id", "S1");
        String staged = null, committed = null;
        try (org.robolectric.android.controller.ActivityController<FormActivity> controller =
                     Robolectric.buildActivity(FormActivity.class, intent).setup()) {
            FormActivity activity = controller.get(); drain(activity);
            Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            try { staged = FacePhotoFiles.stage(context, "students", bitmap); } finally { bitmap.recycle(); }
            field(activity, "selectedPhotoPath", staged); field(activity, "newPhoto", true);
            field(activity, "pendingFaceEmbedding", legacy.clone()); field(activity, "pendingMbf512Embedding", mbf.clone());
            ((EditText) activity.findViewById(R.id.edtStudentName)).setText("Fail Update");
            activity.findViewById(R.id.btnSaveStudent).performClick(); drain(activity);
            StudentEntity afterFailure = stored();
            assertEquals("Original", afterFailure.fullName); assertEquals(oldPhoto.getPath(), afterFailure.photoPath);
            assertNotNull(afterFailure.embedding); assertEquals(192, afterFailure.embedding.length);
            assertNotNull(afterFailure.embedding512); assertEquals(512, afterFailure.embedding512.length);
            assertArrayEquals(legacy, afterFailure.embedding, 0); assertArrayEquals(mbf, afterFailure.embedding512, 0);
            assertTrue(oldPhoto.isFile()); assertTrue(new File(staged).isFile()); assertFalse(activity.isFinishing());
            assertTrue(activity.findViewById(R.id.btnSaveStudent).isEnabled());
            File[] avatars = oldPhoto.getParentFile().listFiles((dir, name) -> name.startsWith("avatar_"));
            assertNotNull(avatars); assertEquals(1, avatars.length);
            helper.getWritableDatabase().execSQL("DROP TRIGGER tv6_fail_update");
            ((EditText) activity.findViewById(R.id.edtStudentName)).setText("Retry Saved");
            activity.findViewById(R.id.btnSaveStudent).performClick(); drain(activity);
            StudentEntity afterRetry = stored(); committed = afterRetry.photoPath;
            assertEquals("Retry Saved", afterRetry.fullName); assertTrue(new File(committed).isFile());
            assertFalse(oldPhoto.exists()); assertFalse(new File(staged).exists());
            assertArrayEquals(legacy, afterRetry.embedding, 0);
            float[] stored512 = databaseWorker.submit(() -> FaceRepository.getInstance(context)
                    .getActive512Embedding("S1", "students")).get(20, TimeUnit.SECONDS);
            assertArrayEquals(mbf, stored512, 0);
            assertEquals(android.app.Activity.RESULT_OK, Shadows.shadowOf(activity).getResultCode());
        } finally {
            FacePhotoFiles.deleteTemp(staged); if (committed != null) new File(committed).delete();
        }
    }
}
