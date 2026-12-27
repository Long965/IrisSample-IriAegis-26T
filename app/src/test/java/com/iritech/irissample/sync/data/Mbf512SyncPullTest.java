package com.iritech.irissample.sync.data;

import android.content.Context;
import android.database.Cursor;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.iritech.irissample.DatabaseHelper;
import com.iritech.irissample.database.face.Mbf512EmbeddingConverter;
import com.iritech.irissample.sync.model.SyncChange;
import java.util.Collections;
import android.graphics.Bitmap;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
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
        if (payload.has("face_embedding_512") && !payload.has("face_embedding_512_model"))
            payload.addProperty("face_embedding_512_model", "mbf");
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

    private String photoPayload(JsonObject payload, int color) {
        Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out);
        bitmap.recycle();
        byte[] bytes = out.toByteArray();
        String sha = StudentPhotoCodec.sha256(bytes);
        payload.addProperty("photo_base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
        payload.addProperty("photo_sha256", sha);
        return sha;
    }

    private String storedSourceSha() {
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT embedding_512_source_sha FROM students WHERE student_id='MBF1'", null)) {
            assertTrue(c.moveToFirst());
            return c.isNull(0) ? null : c.getString(0);
        }
    }

    @Test public void r50PullIsIsolatedAndClearedOnDeletion() {
        JsonObject payload = new JsonObject();
        payload.addProperty("face_embedding_512_model", "r50");
        payload.add("face_embedding_512", vector(512, 0.1f));
        pull(payload);
        assertNull(stored512());
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT embedding_blob FROM face_embeddings_r50 WHERE entity_id='MBF1' AND user_type='students'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals(0.1f, Mbf512EmbeddingConverter.toMbf512(c.getBlob(0))[0], 0f);
        }
        JsonObject deleted = new JsonObject();
        deleted.addProperty("photo_deleted", true);
        pull(deleted);
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT embedding_blob FROM face_embeddings_r50 WHERE entity_id='MBF1' AND user_type='students'", null)) {
            assertFalse(c.moveToFirst());
        }
    }

    @Test public void unknownModelNeverGoesIntoMbf() {
        JsonObject payload = new JsonObject();
        payload.addProperty("face_embedding_512_model", "unknown");
        payload.add("face_embedding_512", vector(512, 0.1f));
        pull(payload);
        assertNull(stored512());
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

    @Test public void validVectorWithPhotoStoresSourceSha() {
        JsonObject payload = new JsonObject();
        String sha = photoPayload(payload, 0xff0000ff);
        payload.add("face_embedding_512", vector(512, 0.6f));
        pull(payload);
        assertNotNull(stored512());
        assertEquals(sha, storedSourceSha());
    }

    @Test public void changedPhotoWithoutValidVectorClearsOldVector() {
        JsonObject first = new JsonObject();
        photoPayload(first, 0xff00ff00);
        first.add("face_embedding_512", vector(512, 0.7f));
        pull(first);
        assertNotNull(stored512());

        JsonObject changed = new JsonObject();
        photoPayload(changed, 0xffff0000);
        pull(changed);
        assertNull(stored512());
        assertNull(storedSourceSha());
    }

    @Test public void deletedPhotoClearsPhotoAndVector() {
        JsonObject first = new JsonObject();
        photoPayload(first, 0xffabcdef);
        first.add("face_embedding_512", vector(512, 0.8f));
        pull(first);

        JsonObject deleted = new JsonObject();
        deleted.addProperty("photo_deleted", true);
        pull(deleted);
        assertNull(stored512());
        assertNull(storedSourceSha());
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT photo_path FROM students WHERE student_id='MBF1'", null)) {
            assertTrue(c.moveToFirst());
            assertTrue(c.isNull(0));
        }
    }

    @Test public void nullPhotoFieldsClearPhotoAndVector() {
        JsonObject first = new JsonObject();
        photoPayload(first, 0xff123456);
        first.add("face_embedding_512", vector(512, 0.9f));
        pull(first);

        JsonObject cleared = new JsonObject();
        cleared.add("photo_base64", JsonNull.INSTANCE);
        cleared.add("photo_sha256", JsonNull.INSTANCE);
        pull(cleared);
        assertNull(stored512());
        assertNull(storedSourceSha());
    }

    @Test public void rebuildQueueWritesValidVectorAndDoesNotRollbackStudent() {
        JsonObject payload = new JsonObject();
        photoPayload(payload, 0xffc0ffee);
        pull(payload);

        float[] vector = new float[512];
        for (int i = 0; i < vector.length; i++) vector[i] = 0.1f + i * 0.0001f;
        int rebuilt = repo.rebuildMissingMbf512Embeddings(path -> vector);
        assertEquals(1, rebuilt);
        assertNotNull(stored512());
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT full_name FROM students WHERE student_id='MBF1'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("Test Student", c.getString(0));
        }
    }

    @Test public void rebuildQueueExtractorErrorKeepsStudentAndRetriesLater() {
        JsonObject payload = new JsonObject();
        photoPayload(payload, 0xff0badc0);
        pull(payload);

        int failed = repo.rebuildMissingMbf512Embeddings(path -> {
            throw new IllegalStateException("detector unavailable");
        });
        assertEquals(0, failed);
        assertNull(stored512());
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT full_name FROM students WHERE student_id='MBF1'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("Test Student", c.getString(0));
        }

        float[] vector = new float[512];
        for (int i = 0; i < vector.length; i++) vector[i] = 0.2f;
        assertEquals(1, repo.rebuildMissingMbf512Embeddings(path -> vector));
        assertNotNull(stored512());
    }
}
