package com.iritech.irissample.sync.data;

import android.content.Context;
import android.database.Cursor;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.iritech.irissample.DatabaseHelper;
import com.iritech.irissample.database.face.Mbf512EmbeddingConverter;
import com.iritech.irissample.sync.model.SyncChange;
import java.util.Collections;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** JVM/Robolectric only: MBF 512D handling of sync pull (not a device test). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class Mbf512SyncPullTest {
    private Context context;
    private DatabaseHelper helper;
    private SQLiteSyncRepository repo;
    private long seq = 0;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        helper = DatabaseHelper.getInstance(context);
        repo = new SQLiteSyncRepository(context);
    }

    @After public void cleanup() {
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    private static JsonArray vector(int size, float base) {
        JsonArray array = new JsonArray();
        for (int i = 0; i < size; i++) array.add(new JsonPrimitive(base + i * 0.001f));
        return array;
    }

    private static JsonArray zeros(int size) {
        JsonArray array = new JsonArray();
        for (int i = 0; i < size; i++) array.add(new JsonPrimitive(0f));
        return array;
    }

    private void pull(JsonObject payload) {
        payload.addProperty("student_id", "MBF1");
        payload.addProperty("full_name", "Test Student");
        seq++;
        SyncChange change = new SyncChange("mbf", "mbf", "students", "UPDATE", payload, seq * 1000);
        change.setSeq(seq);
        repo.applyPulledChanges(Collections.singletonList(change), seq);
    }

    private byte[] stored512() {
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT embedding_512 FROM students WHERE student_id='MBF1'", null)) {
            assertTrue(c.moveToFirst());
            return c.isNull(0) ? null : c.getBlob(0);
        }
    }

    @Test public void validVectorIsStoredAndReadsBackExactly() {
        JsonObject payload = new JsonObject();
        JsonArray v = vector(512, 0.1f);
        payload.add("face_embedding_512", v);
        pull(payload);
        byte[] blob = stored512();
        assertNotNull(blob);
        float[] back = Mbf512EmbeddingConverter.toMbf512(blob);
        assertNotNull(back);
        assertEquals(v.get(7).getAsFloat(), back[7], 0f);
    }

    @Test public void absentVectorLeavesExistingOneUntouched() {
        JsonObject first = new JsonObject();
        first.add("face_embedding_512", vector(512, 0.2f));
        pull(first);
        byte[] before = stored512();
        JsonObject metadataOnly = new JsonObject();
        metadataOnly.addProperty("email", "kept@example.invalid");
        pull(metadataOnly);
        assertArrayEquals(before, stored512());
    }

    @Test public void malformedVectorsAreIgnoredWithoutFailingTheRow() {
        JsonArray withString = vector(512, 0.3f);
        withString.set(3, new JsonPrimitive("x"));
        JsonElement[] bad = {
                vector(192, 0.3f),                 // wrong dimension
                vector(511, 0.3f),
                withString,                        // non-numeric component
                zeros(512),                        // zero vector is not a usable template
                new JsonPrimitive("not-an-array"),
        };
        for (JsonElement element : bad) {
            JsonObject payload = new JsonObject();
            payload.add("face_embedding_512", element);
            pull(payload);
            assertNull("bad vector must not be stored", stored512());
        }
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT full_name FROM students WHERE student_id='MBF1'", null)) {
            assertTrue("row itself still synced", c.moveToFirst());
            assertEquals("Test Student", c.getString(0));
        }
    }

    @Test public void decoderRejectsNonArrayAndNull() {
        assertNull(SQLiteSyncRepository.decodeRemoteFaceEmbedding512(null));
        assertNull(SQLiteSyncRepository.decodeRemoteFaceEmbedding512(new JsonPrimitive(1)));
        assertNotNull(SQLiteSyncRepository.decodeRemoteFaceEmbedding512(vector(512, 0.5f)));
    }
}
