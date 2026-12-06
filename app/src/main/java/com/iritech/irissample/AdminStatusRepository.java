package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.io.IOException;
import com.iritech.irissample.auth.AuthTokenStore;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import okhttp3.OkHttpClient;
import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.*;

/** Online staff lifecycle transport; status is never inferred from the local profile. */
final class AdminStatusRepository {
    private final Context context;
    private final Bundle identity;
    private final AndroidSyncPrefs prefs;
    private final Api api;

    AdminStatusRepository(Context context, Bundle identity) { this(context, identity, null); }

    AdminStatusRepository(Context context, Bundle identity, okhttp3.Interceptor transport) {
        this.context = context.getApplicationContext();
        this.identity = new Bundle(identity);
        prefs = new AndroidSyncPrefs(this.context);
        AuthTokenStore tokens = AuthTokenStore.persisted(this.context);
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS).followRedirects(false)
                .followSslRedirects(false).retryOnConnectionFailure(false)
                .addInterceptor(chain -> {
                    if (!authorized()) throw new IOException("Session changed");
                    String token = tokens.getAuthToken();
                    if (token == null || token.isEmpty()) throw new IOException("Session changed");
                    return chain.proceed(chain.request().newBuilder()
                            .header("Authorization", "Bearer " + token).build());
                });
        if (transport != null) builder.addInterceptor(transport);
        api = new Retrofit.Builder()
                .baseUrl(SyncApiFactory.normalizeAndValidateBaseUrl(identity.getString("server")))
                .callbackExecutor(command -> new android.os.Handler(android.os.Looper.getMainLooper()).post(command))
                .client(builder.build()).addConverterFactory(GsonConverterFactory.create())
                .build().create(Api.class);
    }

    boolean authorized() {
        String email = identity.getString("email");
        return identity.getBoolean("serverMode") && prefs.isServerMode()
                && identity.getLong("generation", -1) == prefs.getSessionGeneration()
                && email != null && Objects.equals(email, AccessPolicy.email())
                && Objects.equals(identity.getString("server"), prefs.getServerUrl())
                && Objects.equals(identity.getString("account"), prefs.getServerAccountId())
                && Objects.equals(identity.getString("scope"), prefs.getScopeSignature())
                && !prefs.isAccountTransitionPending() && !prefs.isScopeInvalid()
                && prefs.getAuthToken() != null && !prefs.getAuthToken().isEmpty()
                && "SUPER_ADMIN".equals(DatabaseHelper.getInstance(context).getAdminRole(email));
    }

    private void requireAccess() { if (!authorized()) throw new SecurityException("Session changed"); }

    Call<Directory> search(String id, int offset) {
        requireAccess();
        if (offset < 0 || (id != null && (id.length() > 255 || hasControl(id))))
            throw new IllegalArgumentException("Invalid search");
        return api.search(id, 100, offset);
    }

    Call<Reply> change(String id, boolean active, String reason) {
        requireAccess();
        if (id == null || id.trim().isEmpty() || id.length() > 255 || hasControl(id)
                || reason == null || reason.length() > 500 || hasControl(reason) || reason.trim().isEmpty())
            throw new IllegalArgumentException("Invalid account or reason");
        return api.change(id, new Change(active, reason.trim()));
    }

    private static boolean hasControl(String value) {
        for (int i = 0; i < value.length(); i++)
            if (value.charAt(i) < 32 || value.charAt(i) == 127) return true;
        return false;
    }

    Call<AuditDirectory> audit(Map<String, String> filters, int offset) {
        requireAccess();
        if (offset < 0 || filters == null) throw new IllegalArgumentException("Invalid audit query");
        Map<String, String> query = new LinkedHashMap<>();
        for (Map.Entry<String, String> filter : filters.entrySet()) {
            String key = filter.getKey(), value = filter.getValue();
            int maximum;
            switch (key) {
                case "actor_id": case "target_id": maximum = 255; break;
                case "action": maximum = 64; break;
                case "target_type": maximum = 32; break;
                case "actor_type": case "result": maximum = 16; break;
                case "request_id": maximum = 36; break;
                case "date_from": case "date_to": maximum = 10; break;
                default: throw new IllegalArgumentException("Invalid audit filter");
            }
            if (value == null || value.trim().isEmpty() || value.length() > maximum || hasControl(value))
                throw new IllegalArgumentException("Invalid audit value");
            query.put(key, value);
        }
        return api.audit(query, 100, offset);
    }

    interface Api {
        @GET("api/v1/audit-events/{id}") Call<AuditDetail> auditDetail(@Path("id") String id);
        @GET("api/v1/audit-events") Call<AuditDirectory> audit(@QueryMap Map<String, String> filters,
                @Query("limit") int limit, @Query("offset") int offset);
        @GET("api/v1/admins") Call<Directory> search(@Query("q") String id,
                @Query("limit") int limit, @Query("offset") int offset);
        @POST("api/v1/admins/{id}/status") Call<Reply> change(@Path("id") String id, @Body Change change);
    }
    static final class Change {
        final boolean is_active;
        final String reason;
        Change(boolean active, String reason) { is_active = active; this.reason = reason; }
    }
    static final class Admin { String admin_id, email, role, full_name, admin_code; Boolean is_active; }
    static final class Directory { List<Admin> items; Integer total, limit, offset, count; }
    static final class Reply { Admin admin; Boolean changed; }
    static final class AuditEvent {
        String event_id, request_id, actor_type, actor_id, action, target_type, target_id, result, occurred_at;
    }
    static final class AuditDirectory {
        List<AuditEvent> items; Integer total, limit, offset, count; Boolean has_more;
    }
    Call<AuditDetail> auditDetail(String id) {
        requireAccess();
        if (id == null || id.trim().isEmpty() || id.length() > 36 || hasControl(id))
            throw new IllegalArgumentException("Invalid event");
        return api.auditDetail(id);
    }
    static final class AuditDetail { AuditEvent event; History detail; }
    static final class History {
        String admin_id, session_id, student_id, reason, from_state, to_state;
        String before_status, before_method, after_status, after_method;
        Boolean is_active; Integer version;
    }
}
