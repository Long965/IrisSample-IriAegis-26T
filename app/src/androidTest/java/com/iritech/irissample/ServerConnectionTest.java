package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.iritech.irissample.auth.AuthRepository;
import com.iritech.irissample.auth.LoginResponse;
import com.iritech.irissample.sync.api.RetrofitSyncApi;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.data.SQLiteSyncRepository;
import com.iritech.irissample.sync.data.ServerModeRepository;
import com.iritech.irissample.sync.manager.SyncManager;
import com.iritech.irissample.sync.model.CheckinFaceResponse;
import com.iritech.irissample.sync.model.SyncResult;
import com.google.gson.JsonObject;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Opt-in live-server test. All Android data uses isolated databases/preferences. */
@RunWith(AndroidJUnit4.class)
public class ServerConnectionTest {
    @Test public void scopedStorageBackupRestoresAnIsolatedDatabaseWithoutStoragePermission() throws Exception {
        Context base = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IsolatedContext context = new IsolatedContext(base, UUID.randomUUID().toString());
        File backup = null;
        String previousEmail = AccessPolicy.email();
        String actor = "backup-qa@example.invalid";
        DatabaseHelper.resetInstance();
        try {
            try (DatabaseHelper helper = new DatabaseHelper(context)) {
                assertTrue(helper.insertSuperAdmin(actor, "instrumentation-only-password", "QA", "", "", "", null, ""));
                AccessPolicy.signIn(actor);
                helper.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('BACKUP_TEST','Before backup')");
            }
            BackupRestoreHelper backups = new BackupRestoreHelper(context);
            backup = backups.backupDatabase("instrumentation-only-password");
            assertNotNull("Backup must work without WRITE_EXTERNAL_STORAGE", backup);
            assertTrue(backup.isFile());
            assertTrue(backup.getCanonicalPath().startsWith(context.root.getCanonicalPath() + File.separator));
            try (DatabaseHelper helper = new DatabaseHelper(context)) {
                helper.getWritableDatabase().execSQL("DELETE FROM students WHERE student_id='BACKUP_TEST'");
            }
            assertTrue(backups.restoreDatabase(backup, "instrumentation-only-password"));
            try (DatabaseHelper helper = new DatabaseHelper(context)) {
                assertEquals("Before backup", studentName(helper, "BACKUP_TEST"));
            }
        } finally {
            if (previousEmail == null) AccessPolicy.signOut();
            else AccessPolicy.signIn(previousEmail);
            DatabaseHelper.resetInstance();
            if (backup != null) backup.delete();
            context.deleteDatabase("attendance.db");
        }
    }

    @Test public void loginAndSyncBetweenTwoIndependentAndroidDatabases() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        String serverUrl = args.getString("server_url");
        String email = args.getString("server_email");
        String password = args.getString("server_password");
        Assume.assumeTrue("Pass server_url, server_email and server_password for live tests",
                serverUrl != null && email != null && password != null);

        Context base = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String runId = UUID.randomUUID().toString().replace("-", "");
        IsolatedContext deviceA = new IsolatedContext(base, runId + "a");
        IsolatedContext deviceB = new IsolatedContext(base, runId + "b");
        AndroidSyncPrefs prefsA = new AndroidSyncPrefs(deviceA);
        AndroidSyncPrefs prefsB = new AndroidSyncPrefs(deviceB);
        prefsA.setServerUrl(serverUrl);
        prefsB.setServerUrl(serverUrl);
        prefsA.setServerMode(true);
        prefsB.setServerMode(true);

        CountDownLatch loginFinished = new CountDownLatch(1);
        AtomicReference<LoginResponse> login = new AtomicReference<>();
        AtomicReference<String> loginError = new AtomicReference<>();
        new AuthRepository(deviceA).login(email, password, new AuthRepository.LoginCallback() {
            @Override public void onSuccess(LoginResponse response) {
                login.set(response);
                loginFinished.countDown();
            }
            @Override public void onError(String message) {
                loginError.set(message);
                loginFinished.countDown();
            }
        });
        assertTrue("Login timed out", loginFinished.await(40, TimeUnit.SECONDS));
        assertNotNull("Login failed: " + loginError.get(), login.get());
        prefsA.setAuthToken(login.get().accessToken);
        prefsB.setAuthToken(login.get().accessToken);
        prefsA.setRefreshToken(login.get().refreshToken);
        prefsB.setRefreshToken(login.get().refreshToken);
        SyncApiFactory.initialize(deviceA);

        String studentId = "DK" + runId.substring(0, 8).toUpperCase(java.util.Locale.ROOT);
        try (SQLiteSyncRepository repoA = new SQLiteSyncRepository(deviceA);
             SQLiteSyncRepository repoB = new SQLiteSyncRepository(deviceB);
             DatabaseHelper helperA = new DatabaseHelper(deviceA);
             DatabaseHelper helperB = new DatabaseHelper(deviceB)) {
            SyncManager managerA = new SyncManager(new RetrofitSyncApi(prefsA), repoA, prefsA, null);
            SyncManager managerB = new SyncManager(new RetrofitSyncApi(prefsB), repoB, prefsB, null);
            try {
                assertSynced(managerA);
                assertTrue("Seeded server admins must arrive in SQLite", count(helperA, "admin", null) > 0);

                ContentValues student = new ContentValues();
                student.put("student_id", studentId);
                student.put("full_name", "Docker device A");
                student.put("uuid", UUID.randomUUID().toString());
                helperA.getWritableDatabase().insertOrThrow("students", null, student);
                assertTrue("SQLite insert must enter the outbox", repoA.getPendingCount() > 0);
                assertTrue("Android must push to the server", assertSynced(managerA).getPushedCount() > 0);
                assertEquals(0, repoA.getPendingCount());

                assertSynced(managerB);
                assertEquals("Docker device A", studentName(helperB, studentId));

                ContentValues edit = new ContentValues();
                edit.put("full_name", "Docker device B");
                assertEquals(1, helperB.getWritableDatabase().update("students", edit,
                        "student_id=?", new String[]{studentId}));
                assertTrue("Local edits must enter the outbox", repoB.getPendingCount() > 0);
                assertTrue("Device B must push its edit", assertSynced(managerB).getPushedCount() > 0);
                assertSynced(managerA);
                assertEquals("Docker device B", studentName(helperA, studentId));

                assertEquals(1, helperA.getWritableDatabase().delete("students",
                        "student_id=?", new String[]{studentId}));
                assertTrue(assertSynced(managerA).getPushedCount() > 0);
                assertSynced(managerB);
                // The receiver keeps the tombstone for history and later re-enrollment.
                try (Cursor row = helperB.getReadableDatabase().rawQuery(
                        "SELECT deleted_at FROM students WHERE student_id=?", new String[]{studentId})) {
                    assertTrue("Expected the synchronized student tombstone", row.moveToFirst());
                    assertFalse("Deleted student is still active", row.isNull(0));
                    assertTrue("Expected a deletion timestamp", row.getLong(0) > 0);
                    assertFalse("Duplicate student after delete", row.moveToNext());
                }
                assertEquals(0, repoA.getPendingCount());
                assertEquals(0, repoB.getPendingCount());
            } finally {
                // Only touch this test's unique student if an earlier assertion failed.
                helperA.getWritableDatabase().delete("students", "student_id=?", new String[]{studentId});
                managerA.sync();
            }
        } finally {
            SyncApiFactory.clearCache();
            DatabaseHelper.resetInstance();
            deviceA.deleteDatabase("attendance.db");
            deviceB.deleteDatabase("attendance.db");
            deviceA.clearPreferences();
            deviceB.clearPreferences();
        }
    }

    @Test public void registerFaceThenCheckInAgainstTheQaServer() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        String url = args.getString("server_url");
        String email = args.getString("server_email");
        String password = args.getString("server_password");
        String subject = args.getString("face_subject");
        String fixture = args.getString("face_fixture");
        Assume.assumeTrue("Provide an isolated QA server, subject and permitted photo fixture",
                url != null && email != null && password != null && subject != null && fixture != null);

        Context base = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IsolatedContext context = new IsolatedContext(base, UUID.randomUUID().toString());
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerUrl(url);
        prefs.setServerMode(true);

        CountDownLatch loginFinished = new CountDownLatch(1);
        AtomicReference<LoginResponse> login = new AtomicReference<>();
        new AuthRepository(context).login(email, password, new AuthRepository.LoginCallback() {
            @Override public void onSuccess(LoginResponse result) {
                login.set(result);
                loginFinished.countDown();
            }
            @Override public void onError(String message) { loginFinished.countDown(); }
        });
        assertTrue("Login timed out", loginFinished.await(30, TimeUnit.SECONDS));
        assertNotNull("Server login failed", login.get());
        prefs.setAuthToken(login.get().accessToken);
        prefs.setRefreshToken(login.get().refreshToken);

        Bitmap bitmap = BitmapFactory.decodeFile(new File(base.getExternalFilesDir(null), fixture).getPath());
        assertNotNull("QA photo did not decode", bitmap);
        String path = FacePhotoFiles.stage(context, "students", bitmap);
        bitmap.recycle();
        File photo = new File(path);
        String id = "FACE_ANDROID_" + UUID.randomUUID().toString();
        String checkinPassword = "2468";
        ServerModeRepository repository = new ServerModeRepository(context);
        DatabaseHelper.resetInstance();
        DatabaseHelper local = DatabaseHelper.getInstance(context);
        try (SQLiteSyncRepository cache = new SQLiteSyncRepository(context)) {
            JsonObject result = awaitFace(callback -> repository.registerStudentOnline(
                    id, "Android Face QA", "", "", subject, checkinPassword, photo, callback));
            assertEquals(id, result.get("student_id").getAsString());
            assertSynced(new SyncManager(new RetrofitSyncApi(prefs), cache, prefs, null));
            assertEquals("Android Face QA", studentName(local, id));
            assertEquals("Android Face QA", local.verifyCheckinPassword(id, checkinPassword));

            String uuid = UUID.randomUUID().toString();
            for (int attempt = 0; attempt < 2; attempt++) {
                CheckinFaceResponse face = awaitFace(callback -> repository.checkinFaceOnline(
                        id, subject, "08:15:00", "2026-11-30", uuid, photo, callback));
                assertTrue(face.hasMatchResult() && face.isMatched());
                assertEquals(id, face.getStudentId());
            }
            assertSynced(new SyncManager(new RetrofitSyncApi(prefs), cache, prefs, null));
            assertEquals(1, count(local, "checkin_history", id));
        } finally {
            FacePhotoFiles.deleteTemp(path);
            SyncApiFactory.clearCache();
            DatabaseHelper.resetInstance();
            context.deleteDatabase("attendance.db");
            context.clearPreferences();
        }
    }

    private interface FaceCall<T> {
        void send(ServerModeRepository.ApiCallback<T> callback);
    }

    private static <T> T awaitFace(FaceCall<T> call) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<T> response = new AtomicReference<>();
        AtomicReference<String> error = new AtomicReference<>();
        call.send(new ServerModeRepository.ApiCallback<T>() {
            @Override public void onSuccess(T value) {
                response.set(value);
                done.countDown();
            }
            @Override public void onError(String message, String code) {
                error.set(code);
                done.countDown();
            }
        });
        assertTrue("Face API timed out", done.await(35, TimeUnit.SECONDS));
        assertNotNull("Face API failed: " + error.get(), response.get());
        return response.get();
    }

    private SyncResult assertSynced(SyncManager manager) {
        SyncResult result = manager.sync();
        assertTrue(result.toString(), result.isSuccess());
        assertEquals(result.toString(), 0, result.getFailedCount());
        return result;
    }

    private String studentName(DatabaseHelper helper, String studentId) {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                "SELECT full_name FROM students WHERE student_id=?", new String[]{studentId})) {
            assertTrue("Student was not pulled from the server", cursor.moveToFirst());
            return cursor.getString(0);
        }
    }

    private long count(DatabaseHelper helper, String table, String studentId) {
        String where = studentId == null ? "" : " WHERE student_id=?";
        try (Cursor cursor = helper.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + table + where,
                studentId == null ? null : new String[]{studentId})) {
            assertTrue(cursor.moveToFirst());
            return cursor.getLong(0);
        }
    }

    private static final class IsolatedContext extends ContextWrapper {
        private final File root;
        private final String preferencePrefix;
        IsolatedContext(Context base, String id) {
            super(base);
            root = new File(base.getCacheDir(), "server-connection-test/" + id);
            if (!root.isDirectory() && !root.mkdirs()) throw new IllegalStateException("Cannot create test database directory");
            preferencePrefix = "server-connection-" + id + "-";
        }
        @Override public Context getApplicationContext() { return this; }
        @Override public File getFilesDir() { return directory("files"); }
        @Override public File getCacheDir() { return directory("cache"); }
        @Override public File getExternalFilesDir(String type) { return directory("external/" + (type == null ? "" : type)); }
        private File directory(String name) {
            File dir = new File(root, name);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Cannot create test directory");
            return dir;
        }
        @Override public File getDatabasePath(String name) {
            // SQLiteOpenHelper may supply an absolute path for the audit database.
            return new File(root, new File(name).getName());
        }
        @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory) {
            return SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory);
        }
        @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory,
                                                              DatabaseErrorHandler handler) {
            return SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).getPath(), factory, handler);
        }
        @Override public boolean deleteDatabase(String name) { return SQLiteDatabase.deleteDatabase(getDatabasePath(name)); }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return super.getSharedPreferences(preferencePrefix + name, mode);
        }
        void clearPreferences() {
            getSharedPreferences("attendance_sync_preferences", MODE_PRIVATE).edit().clear().commit();
        }
    }
}
