package com.iritech.irissample;

import android.content.Intent;
import android.os.Looper;
import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LocalModelInitializationRobolectricTest {
    public static class BrokenModelActivity extends AddStudentActivity {
        @Override void initializeLocalPhotoTools() { throw new IllegalStateException("Cannot initialize model"); }
    }
    public static class MissingNativeModelActivity extends AddStudentActivity {
        @Override void initializeLocalPhotoTools() { throw new UnsatisfiedLinkError("Missing native model runtime"); }
    }
    @Test public void modelInitializationFailureReturnsControlToForm() throws Exception {
        assertRecoverable(BrokenModelActivity.class);
    }
    @Test public void nativeRuntimeLoadFailureReturnsControlToForm() throws Exception {
        assertRecoverable(MissingNativeModelActivity.class);
    }
    private <T extends AddStudentActivity> void assertRecoverable(Class<T> type) throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        db.getWritableDatabase().execSQL("INSERT INTO admin(admin_id,email,role,full_name) VALUES('A','qa@example.test','SUPER_ADMIN','QA')");
        AccessPolicy.signIn("qa@example.test");
        try (org.robolectric.android.controller.ActivityController<T> controller =
                     Robolectric.buildActivity(type, new Intent()).setup()) {
            Field workerField = AddStudentActivity.class.getDeclaredField("worker"); workerField.setAccessible(true);
            ((ExecutorService) workerField.get(controller.get())).submit(() -> {}).get(20, TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(controller.get().findViewById(R.id.btnSaveStudent).isEnabled());
            assertNotNull(org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertFalse(controller.get().isFinishing());
        } finally {
            AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        }
    }
}
