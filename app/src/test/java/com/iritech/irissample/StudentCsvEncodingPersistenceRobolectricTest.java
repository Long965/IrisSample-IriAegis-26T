package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.sync.data.SQLiteSyncRepository;
import com.iritech.irissample.sync.api.SyncApiService;
import com.iritech.irissample.sync.model.SyncChange;
import com.iritech.irissample.sync.model.SyncPushRequest;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StudentCsvEncodingPersistenceRobolectricTest {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Context context;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin(
                "csv-encoding@example.invalid", "test-only-password", "QA Admin", "", "", "", null, ""));
        AccessPolicy.signIn("csv-encoding@example.invalid");
        DatabaseHelper.getInstance(context).getWritableDatabase().execSQL("DELETE FROM sync_outbox");
    }

    @After public void cleanup() {
        worker.shutdownNow();
        AccessPolicy.signOut();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }

    @Test public void utf8AndBomSurviveSqlitePushJsonAndPull() throws Exception {
        worker.submit(() -> {
            FaceRepository repo = FaceRepository.getInstance(context);
            for (String prefix : new String[]{"UTF", "BOM"}) {
                String csv = (prefix.equals("BOM") ? "\uFEFF" : "") + StudentCsvEncodingTest.csv(prefix);
                assertEquals(8, StudentImport.save(StudentCsvEncodingTest.read(csv.getBytes(StandardCharsets.UTF_8)),
                        repo, null, () -> true).added);
                for (int i = 0; i < 8; i++)
                    assertEquals(StudentCsvEncodingTest.NAMES[i], repo.students().getById(prefix + i).fullName);
            }
            try (SQLiteSyncRepository sync = new SQLiteSyncRepository(context)) {
                List<SyncChange> changes = sync.getPendingChanges(100);
                SyncPushRequest wire = new Gson().fromJson(new Gson().toJson(
                        new SyncPushRequest("csv-test", changes)), SyncPushRequest.class);
                assertPushWire(wire);
                int students = 0;
                long seq = 0;
                for (SyncChange change : wire.getChanges()) {
                    if (!"students".equals(change.getTableName())) continue;
                    String id = change.getPayload().get("student_id").getAsString();
                    String expected = StudentCsvEncodingTest.NAMES[Integer.parseInt(id.substring(3))];
                    assertEquals(expected, change.getPayload().get("full_name").getAsString());
                    sync.markSynced(Collections.singletonList(change.getChangeId()));
                    // Apply an equivalent remote row under a distinct identity to exercise Pull inserts.
                    com.google.gson.JsonObject payload = new JsonParser().parse(change.getPayload().toString()).getAsJsonObject();
                    payload.addProperty("student_id", "REMOTE_" + id);
                    payload.addProperty("uuid", "remote-" + change.getUuid());
                    SyncChange remote = new SyncChange("remote-" + change.getChangeId(),
                            "remote-" + change.getUuid(), "students", "INSERT", payload, System.currentTimeMillis());
                    remote.setSeq(++seq);
                    sync.applyPulledChanges(Collections.singletonList(remote), seq);
                    assertEquals(expected, repo.students().getById("REMOTE_" + id).fullName);
                    students++;
                }
                assertEquals(16, students);
                assertEquals(0, sync.getPendingCount());
            }
            return null;
        }).get(60, TimeUnit.SECONDS);
        for (int i = 0; i < StudentCsvEncodingTest.NAMES.length; i++) {
            final String id = "UTF" + i;
            StudentEntity stored = worker.submit(() -> FaceRepository.getInstance(context)
                    .students().getById(id)).get(10, TimeUnit.SECONDS);
            StudentManagementActivity.StudentItem item = new StudentManagementActivity.StudentItem(
                    stored.studentId, stored.fullName, stored.email, stored.phone, false, null);
            StudentMgmtAdapter adapter = new StudentMgmtAdapter(Collections.singletonList(item), null);
            Context themed = new android.view.ContextThemeWrapper(context, R.style.AppTheme);
            StudentMgmtAdapter.ViewHolder holder = adapter.onCreateViewHolder(new android.widget.FrameLayout(themed), 0);
            adapter.onBindViewHolder(holder, 0);
            assertEquals(StudentCsvEncodingTest.NAMES[i], holder.tvName.getText().toString());
        }
    }

    private void assertPushWire(SyncPushRequest request) throws Exception {
        okhttp3.OkHttpClient client = new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> {
            okio.Buffer buffer = new okio.Buffer();
            chain.request().body().writeTo(buffer);
            com.google.gson.JsonArray changes = new JsonParser().parse(buffer.readUtf8()).getAsJsonObject()
                    .getAsJsonArray("changes");
            int students = 0;
            for (com.google.gson.JsonElement element : changes) {
                com.google.gson.JsonObject change = element.getAsJsonObject();
                if (!"students".equals(change.get("table_name").getAsString())) continue;
                com.google.gson.JsonObject payload = change.getAsJsonObject("payload");
                int index = Integer.parseInt(payload.get("student_id").getAsString().substring(3));
                assertEquals(StudentCsvEncodingTest.NAMES[index], payload.get("full_name").getAsString());
                students++;
            }
            assertEquals(16, students);
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200).message("OK").body(okhttp3.ResponseBody.create(
                            okhttp3.MediaType.parse("application/json"), "{}")).build();
        }).build();
        SyncApiService service = new retrofit2.Retrofit.Builder().baseUrl("http://localhost:5000/")
                .client(client).addConverterFactory(retrofit2.converter.gson.GsonConverterFactory.create())
                .build().create(SyncApiService.class);
        assertTrue(service.pushChanges(request).execute().isSuccessful());
    }

    private long count(String table) {
        try (Cursor cursor = DatabaseHelper.getInstance(context).getReadableDatabase()
                .rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            assertTrue(cursor.moveToFirst()); return cursor.getLong(0);
        }
    }

    @Test public void invalidFilesAndDirectBatchesNeverWriteOrEnqueueAnything() throws Exception {
        worker.submit(() -> {
            FaceRepository repo = FaceRepository.getInstance(context);
            StudentEntity existing = new StudentEntity("OLD", "Đỗ Thị Ánh", "", "", null, "123456", null);
            repo.insertStudentWithoutFace(existing);
            StudentEntity before = repo.students().getById("OLD");
            long outboxBefore = count("sync_outbox"), enrollmentBefore = count("enrollments");
            byte[] valid = (StudentCsvEncodingTest.csv("NEW") + "BAD,").getBytes(StandardCharsets.UTF_8);
            byte[] invalid = java.util.Arrays.copyOf(valid, valid.length + 1);
            invalid[valid.length] = (byte) 0xC3;
            for (byte[] bytes : new byte[][]{invalid, StudentCsvEncodingTest.windows1258Fixture(),
                    (StudentCsvEncodingTest.csv("NEW") + "BAD,\uFFFD\n").getBytes(StandardCharsets.UTF_8)}) {
                assertThrows(StudentCsvReader.EncodingException.class, () ->
                        StudentImport.save(StudentCsvEncodingTest.read(bytes), repo, "M1", () -> true));
                assertEquals(1, count("students"));
                assertEquals(outboxBefore, count("sync_outbox"));
                assertEquals(enrollmentBefore, count("enrollments"));
            }
            for (int field = 0; field < 7; field++) {
                StudentCsvParser.Result parsed = StudentCsvEncodingTest.read(StudentCsvEncodingTest.csv("NEW").getBytes(StandardCharsets.UTF_8));
                StudentEntity bad = parsed.students.get(7);
                switch (field) {
                    case 0: bad.studentId += "\uFFFD"; break;
                    case 1: bad.fullName += "\uFFFD"; break;
                    case 2: bad.email = "\uFFFD"; break;
                    case 3: bad.phone = "\uFFFD"; break;
                    case 4: bad.photoPath = "\uFFFD"; break;
                    case 5: bad.checkinPassword = "\uFFFD"; break;
                    default: bad.uuid = "\uFFFD";
                }
                assertThrows(StudentCsvReader.EncodingException.class, () ->
                        StudentImport.save(parsed, repo, null, () -> true));
                assertEquals(1, count("students")); assertEquals(outboxBefore, count("sync_outbox"));
            }
            StudentEntity after = repo.students().getById("OLD");
            assertEquals(before.fullName, after.fullName);
            assertEquals(before.checkinPassword, after.checkinPassword);
            assertEquals(before.uuid, after.uuid);
            return null;
        }).get(60, TimeUnit.SECONDS);
    }
}
