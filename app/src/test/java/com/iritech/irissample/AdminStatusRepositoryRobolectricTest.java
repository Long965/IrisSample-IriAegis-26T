package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.database.face.FaceDatabase;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic local fixtures and intercepted HTTP only; no live server or device. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class AdminStatusRepositoryRobolectricTest {
    private Context context;
    private AndroidSyncPrefs prefs;
    private final AtomicInteger sends = new AtomicInteger();
    private Request request;
    private String body;
    private AdminStatusRepository repo;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin("super@example.invalid", "fixture-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        prefs = new AndroidSyncPrefs(context); prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:5000/"); prefs.setServerAccountId("super");
        prefs.setScopeSignature("scope-one"); prefs.setAuthToken("synthetic-access");
        prefs.setAccountTransitionPending(false); prefs.setScopeInvalid(false);
        repo = create(AttendanceSessionRepository.identity(context));
    }

    private AdminStatusRepository create(Bundle identity) {
        return new AdminStatusRepository(context, identity, chain -> {
            sends.incrementAndGet(); request = chain.request();
            if (request.body() != null) { okio.Buffer out = new okio.Buffer(); request.body().writeTo(out); body = out.readUtf8(); }
            String json = request.method().equals("POST")
                    ? "{\"admin\":{\"admin_id\":\"teacher\",\"is_active\":false},\"changed\":true}"
                    : "{\"items\":[{\"admin_id\":\"teacher\",\"is_active\":false}],\"total\":1,\"limit\":100,\"offset\":0,\"count\":1}";
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        });
    }

    @After public void cleanup() {
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    @Test public void loadsServerStatusWithExactSearchAndPagination() throws Exception {
        assertTrue("Captured Super Admin must be authorized", repo.authorized());
        AdminStatusRepository.Directory result = repo.search("teacher", 0).execute().body();
        assertNotNull(result); assertEquals(Boolean.FALSE, result.items.get(0).is_active);
        assertEquals("/api/v1/admins", request.url().encodedPath());
        assertEquals("teacher", request.url().queryParameter("q"));
        assertEquals("100", request.url().queryParameter("limit"));
        assertEquals("0", request.url().queryParameter("offset"));
        assertEquals("Bearer synthetic-access", request.header("Authorization"));
    }

    @Test public void writesExplicitStatusAndTrimmedReason() throws Exception {
        AdminStatusRepository.Reply result = repo.change("teacher", false, "  Reviewed account  ").execute().body();
        assertNotNull(result); assertEquals(Boolean.TRUE, result.changed);
        assertEquals("/api/v1/admins/teacher/status", request.url().encodedPath());
        com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
        assertEquals(2, json.size()); assertFalse(json.get("is_active").getAsBoolean());
        assertEquals("Reviewed account", json.get("reason").getAsString());
    }

    @Test public void rejectsInvalidReasonBeforeAnyTransmission() {
        for (String reason : new String[]{null, "  ", "line\nbreak", new String(new char[501]).replace('\0', 'x')})
            assertThrows(IllegalArgumentException.class, () -> repo.change("teacher", false, reason));
        assertEquals(0, sends.get());
    }

    @Test public void scopeChangeBlocksPreviouslyCreatedWrite() {
        retrofit2.Call<AdminStatusRepository.Reply> call = repo.change("teacher", false, "Reviewed");
        prefs.setScopeSignature("scope-two");
        assertFalse(repo.authorized()); assertThrows(IOException.class, call::execute);
        assertEquals(0, sends.get());
    }

    @Test public void changedGenerationBlocksPreviouslyCreatedWrite() {
        Bundle stale = AttendanceSessionRepository.identity(context);
        stale.putLong("generation", stale.getLong("generation") - 1);
        AdminStatusRepository staleRepo = create(stale);
        assertFalse(staleRepo.authorized());
        assertThrows(SecurityException.class, () -> staleRepo.change("teacher", true, "Reviewed"));
        assertEquals(0, sends.get());
    }

    @Test public void offlineOrSignedOutCannotLoadOrWrite() {
        prefs.setServerMode(false); assertFalse(repo.authorized());
        assertThrows(SecurityException.class, () -> repo.search("teacher", 0));
        prefs.setServerMode(true); AccessPolicy.signOut(); assertFalse(repo.authorized());
        assertThrows(SecurityException.class, () -> repo.change("teacher", true, "Reviewed"));
        assertEquals(0, sends.get());
    }
    @Test public void auditUsesBoundedExactEncodedFiltersAndCapturedSession() throws Exception {
        java.util.Map<String, String> filters = new java.util.LinkedHashMap<>();
        filters.put("actor_id", "exact + & / id"); filters.put("date_to", "2026-12-05");
        repo.audit(filters, 100).execute();
        assertEquals("/api/v1/audit-events", request.url().encodedPath());
        assertEquals("exact + & / id", request.url().queryParameter("actor_id"));
        assertEquals("2026-12-05", request.url().queryParameter("date_to"));
        assertEquals("100", request.url().queryParameter("offset"));
        assertEquals("100", request.url().queryParameter("limit"));
        retrofit2.Call<AdminStatusRepository.AuditDirectory> pending = repo.audit(filters, 0);
        prefs.setScopeSignature("scope-two");
        assertThrows(IOException.class, pending::execute); assertEquals(1, sends.get());
        assertThrows(SecurityException.class, () -> repo.audit(filters, 0));
    }
    @Test public void auditRejectsUnsupportedBlankAndControlFilters() {
        for (String key : new String[]{"unknown", "limit", "offset"}) {
            java.util.Map<String, String> filters = java.util.Collections.singletonMap(key, "1");
            assertThrows(IllegalArgumentException.class, () -> repo.audit(filters, 0));
        }
        for (String value : new String[]{"  ", "line\nbreak", "TOO_LONG_ACTOR_TYPE"}) {
            java.util.Map<String, String> filters = java.util.Collections.singletonMap("actor_type", value);
            assertThrows(IllegalArgumentException.class, () -> repo.audit(filters, 0));
        }
        assertThrows(IllegalArgumentException.class, () -> repo.audit(java.util.Collections.emptyMap(), -1));
        assertEquals(0, sends.get());
    }

}
