package com.iritech.irissample.sync.data;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.google.gson.JsonObject;
import com.iritech.irissample.DatabaseHelper;
import com.iritech.irissample.sync.api.SyncApi;
import com.iritech.irissample.sync.manager.SyncManager;
import com.iritech.irissample.sync.model.*;
import com.iritech.irissample.sync.util.SyncLogger;
import java.io.IOException;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic SQLite/outbox fixtures only; no real student, image or API. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AttendanceDateSyncRobolectricTest {
    private Context context;
    private DatabaseHelper helper;
    private SQLiteDatabase db;
    private SQLiteSyncRepository repository;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        helper = DatabaseHelper.getInstance(context); db = helper.getWritableDatabase();
        repository = new SQLiteSyncRepository(context);
        helper.applyRemote(() -> {
            db.execSQL("INSERT INTO subjects(subject_id,subject_name,uuid,updated_at) VALUES('M','Course','m',1)");
            db.execSQL("INSERT INTO students(student_id,full_name,uuid,updated_at) VALUES('S','Student','s',1)");
        });
        db.delete("sync_outbox", null, null);
    }
    @After public void cleanup() {
        repository.close(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private void seed(String uuid, String date, String time) {
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,uuid,checkin_date,checkin_time) VALUES('S','M',?,?,?)",
                new Object[]{uuid, date, time});
    }
    private JsonObject payload(String date, String time) {
        JsonObject data = new JsonObject(); data.addProperty("student_id", "S"); data.addProperty("subject_id", "M");
        data.addProperty("checkin_date", date); data.addProperty("checkin_time", time); return data;
    }
    private long count(String sql, String... args) {
        try (Cursor c = db.rawQuery(sql, args)) { assertTrue(c.moveToFirst()); return c.getLong(0); }
    }
    private List<String> snapshot(String table) {
        List<String> rows = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT * FROM " + table + " ORDER BY 1", null)) {
            while (c.moveToNext()) {
                List<String> values = new ArrayList<>();
                for (int i=0; i<c.getColumnCount(); i++) values.add(c.getColumnName(i) + "=" + c.getString(i));
                rows.add(values.toString());
            }
        }
        return rows;
    }
    @Test public void pendingLiveRowUsesIsoCopyWithoutChangingIdentityOrStoredDate() {
        seed("legacy", "28/12/2026", "08:05:14");
        List<String> rows = snapshot("checkin_history"), outbox = snapshot("sync_outbox");
        SyncChange first = repository.getPendingChanges(10).get(0);
        assertEquals("2026-12-28", first.getPayload().get("checkin_date").getAsString());
        assertEquals("legacy", first.getUuid()); assertEquals("08:05:14", first.getPayload().get("checkin_time").getAsString());
        SyncChange again = repository.getPendingChanges(10).get(0);
        assertEquals(first.getChangeId(), again.getChangeId()); assertEquals(first.getUuid(), again.getUuid());
        assertEquals(first.getUpdatedAt(), again.getUpdatedAt()); assertEquals(first.getPayload(), again.getPayload());
        assertEquals(rows, snapshot("checkin_history")); assertEquals(outbox, snapshot("sync_outbox"));
    }
    @Test public void queuedPayloadIsNormalizedEvenWhenStoredRowHasAnotherDate() {
        seed("queued", "2027-01-01", "08:05:14");
        db.execSQL("UPDATE sync_outbox SET payload=?", new Object[]{payload("28/12/2026", "08:05:14").toString()});
        List<String> outbox = snapshot("sync_outbox");
        assertEquals("2026-12-28", repository.getPendingChanges(10).get(0).getPayload().get("checkin_date").getAsString());
        assertEquals(outbox, snapshot("sync_outbox"));
    }
    @Test public void invalidPayloadIsRetainedAsFailedWhileValidItemsCanStillSync() {
        seed("bad", "31/02/2026", "08:05:14"); seed("good", "29/02/2028", "14:00:00");
        List<SyncChange> pending = repository.getPendingChanges(10);
        assertEquals(1, pending.size()); assertEquals("good", pending.get(0).getUuid());
        assertEquals("2028-02-29", pending.get(0).getPayload().get("checkin_date").getAsString());
        assertEquals(1, repository.getFailedCount());
        assertEquals(2, count("SELECT COUNT(*) FROM checkin_history"));
        assertEquals(1, count("SELECT COUNT(*) FROM checkin_history WHERE uuid='bad' AND checkin_date='31/02/2026'"));
    }
    @Test public void mixedHistoryFilterRetainsAllThreeEventsAndOtherDays() {
        seed("a", "28/12/2026", "08:00:00"); seed("b", "2026-12-28", "14:00:00");
        seed("c", "2026-12-28", "18:00:00"); seed("d", "2026-12-29", "08:00:00");
        List<String> before = snapshot("checkin_history");
        for (String filter : new String[]{"28/12/2026", "2026-12-28"})
            assertEquals(3, count("SELECT COUNT(*) FROM checkin_history WHERE " + DatabaseHelper.sqlDateKey("checkin_date") + "=?",
                    DatabaseHelper.dateKey(filter)));
        assertEquals(4, repository.getPendingChanges(10).size()); assertEquals(before, snapshot("checkin_history"));
    }
    @Test public void missingNullAndNonStringInsertDatesAreNotInventedOrUploaded() {
        com.google.gson.JsonElement[] invalid = {null, com.google.gson.JsonNull.INSTANCE,
                new com.google.gson.JsonPrimitive(""), new com.google.gson.JsonPrimitive(20261228),
                new com.google.gson.JsonPrimitive(true), new com.google.gson.JsonArray(), new JsonObject()};
        for (int i=0; i<invalid.length; i++) {
            String uuid = "bad-" + i;
            seed(uuid, "2026-12-28", "08:00:00");
            JsonObject data = payload("2026-12-28", "08:00:00"); data.remove("checkin_date");
            if (invalid[i] != null) data.add("checkin_date", invalid[i]);
            db.execSQL("UPDATE sync_outbox SET payload=? WHERE uuid=?", new Object[]{data.toString(), uuid});
        }
        List<String> rows = snapshot("checkin_history");
        assertTrue(repository.getPendingChanges(10).isEmpty());
        assertEquals(invalid.length, repository.getFailedCount()); assertEquals(rows, snapshot("checkin_history"));
    }
    @Test public void differentUuidsWithSameDateAndTimeAreNotMergedByNormalization() {
        seed("first", "28/12/2026", "08:00:00"); seed("second", "2026-12-28", "08:00:00");
        List<String> rows = snapshot("checkin_history");
        List<SyncChange> pending = repository.getPendingChanges(10);
        assertEquals(2, pending.size()); assertNotEquals(pending.get(0).getUuid(), pending.get(1).getUuid());
        assertNotEquals(pending.get(0).getChangeId(), pending.get(1).getChangeId());
        for (SyncChange item : pending) assertEquals("2026-12-28", item.getPayload().get("checkin_date").getAsString());
        assertEquals(rows, snapshot("checkin_history"));
    }
    @Test public void dateFreeUpdatePatchAndDeleteKeepExistingPayloadAndOperation() {
        seed("patch", "28/12/2026", "08:00:00");
        db.delete("sync_outbox", null, null);
        JsonObject data = new JsonObject(); data.addProperty("checkin_time", "08:05:14");
        db.execSQL("INSERT INTO sync_outbox(uuid,table_name,operation,payload,updated_at) VALUES('patch','checkin_history','UPDATE',?,1)",
                new Object[]{data.toString()});
        db.execSQL("INSERT INTO sync_outbox(uuid,table_name,operation,updated_at) VALUES('deleted','checkin_history','DELETE',1)");
        List<SyncChange> pending = repository.getPendingChanges(10);
        assertEquals(2, pending.size()); assertEquals("UPDATE", pending.get(0).getOperation());
        assertEquals(data, pending.get(0).getPayload()); assertEquals("DELETE", pending.get(1).getOperation());
        assertNull(pending.get(1).getPayload());
    }
    @Test public void pullEchoUsesSameUuidWithoutEnqueueingOrMergingSeparateTimes() {
        seed("legacy", "28/12/2026", "08:05:14"); seed("afternoon", "2026-12-28", "14:00:00");
        List<SyncChange> sent = repository.getPendingChanges(10);
        repository.markSynced(Arrays.asList(sent.get(0).getChangeId(), sent.get(1).getChangeId()));
        long id = count("SELECT checkin_id FROM checkin_history WHERE uuid='legacy'");
        long seq = 0;
        for (String date : new String[]{"2026-12-28", "28/12/2026", "2026-12-28"}) {
            SyncChange echo = new SyncChange("remote", "legacy", "checkin_history", "UPDATE", payload(date, "08:05:14"), 9999999999999L);
            echo.setSeq(++seq); repository.applyPulledChanges(Collections.singletonList(echo), seq);
            assertEquals(2, count("SELECT COUNT(*) FROM checkin_history"));
            assertEquals(id, count("SELECT checkin_id FROM checkin_history WHERE uuid='legacy'"));
            assertEquals(0, repository.getPendingCount());
        }
        assertEquals(1, count("SELECT COUNT(*) FROM checkin_history WHERE uuid='afternoon' AND checkin_time='14:00:00'"));
    }
    @Test public void ambiguousNetworkRetryReusesChangeAndUuidAndNeverResendsAcknowledgedRow() {
        seed("retry", "28/12/2026", "08:05:14");
        InMemorySyncPrefs prefs = new InMemorySyncPrefs(); prefs.setServerMode(true);
        prefs.setServerUrl("https://example.invalid/"); prefs.setAuthToken("synthetic-test-token");
        Set<String> serverRows = new HashSet<>(); List<String> attempts = new ArrayList<>();
        SyncApi api = new SyncApi() {
            @Override public SyncPushResponse push(SyncPushRequest request) throws Exception {
                SyncChange item = request.getChanges().get(0);
                assertEquals("2026-12-28", item.getPayload().get("checkin_date").getAsString());
                attempts.add(item.getChangeId() + ":" + item.getUuid()); serverRows.add(item.getUuid());
                if (attempts.size() == 1) throw new IOException("synthetic lost ACK");
                return new SyncPushResponse(true, Collections.singletonList(item.getChangeId()), null, null);
            }
            @Override public SyncPullResponse pull(long seq, int limit) { return new SyncPullResponse(seq, false, Collections.emptyList()); }
        };
        SyncManager manager = new SyncManager(api, repository, prefs, new SyncLogger.ConsoleLogger());
        assertFalse(manager.sync().isSuccess());
        repository.retryFailedChanges(); // Existing explicit retry path; no format-triggered requeue.
        assertTrue(manager.sync().isSuccess()); assertTrue(manager.sync().isSuccess());
        assertEquals(2, attempts.size()); assertEquals(attempts.get(0), attempts.get(1));
        assertEquals(1, serverRows.size()); assertEquals(1, count("SELECT COUNT(*) FROM checkin_history"));
        assertEquals(0, repository.getPendingCount()); assertEquals(0, repository.getFailedCount());
    }
}
