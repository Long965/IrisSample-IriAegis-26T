package com.iritech.irissample.sync.data;

import android.content.Context;
import android.util.Log;

import com.google.gson.JsonObject;
import com.iritech.irissample.model.EmailRecipient;
import com.iritech.irissample.network.ApiError;
import com.iritech.irissample.network.RecipientJson;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.api.SyncApiService;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import retrofit2.Response;

/**
 * Keeps a subject's report recipients on the server (contract: /subjects/{id}/email-recipients),
 * because POST /subjects/{id}/send-report reads the recipients with is_selected=true from there.
 * Callbacks run on a worker thread.
 */
public final class EmailRecipientRemote {
    private static final String TAG = "EmailRecipientRemote";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    public interface Result<T> {
        void onSuccess(T value);
        void onError(String code, int httpStatus);
    }

    private final Context context;
    private final AndroidSyncPrefs prefs;

    public EmailRecipientRemote(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = new AndroidSyncPrefs(this.context);
    }

    public boolean isAvailable() {
        String token = prefs.getAuthToken();
        return prefs.isServerMode() && token != null && !token.trim().isEmpty();
    }

    public void load(String subjectId, Result<List<EmailRecipient>> result) {
        run(result, service -> {
            List<EmailRecipient> all = new java.util.ArrayList<>();
            while (true) {
                Response<JsonObject> response = service.listEmailRecipients(subjectId, 500, all.size()).execute();
                if (!response.isSuccessful()) return fail(response);
                JsonObject body = response.body();
                if (body == null || !body.has("items") || !body.has("total"))
                    return new Outcome<List<EmailRecipient>>(null, "INVALID_RESPONSE", response.code());
                List<EmailRecipient> page = RecipientJson.list(body);
                all.addAll(page);
                if (all.size() >= body.get("total").getAsInt()) return ok(all);
                if (page.isEmpty())
                    return new Outcome<List<EmailRecipient>>(null, "INVALID_RESPONSE", response.code());
            }
        });
    }

    /** The same single-thread queue serializes CSV imports, manual edits and refreshes. */
    public void addAll(String subjectId, List<EmailRecipient> recipients, Result<Integer> result) {
        run(result, service -> {
            int saved = 0;
            for (EmailRecipient recipient : recipients) {
                Response<JsonObject> response = service.addEmailRecipient(subjectId,
                        RecipientJson.input(recipient)).execute();
                if (response.code() == 409 && recipients.size() > 1) continue;
                if (!response.isSuccessful()) return fail(response);
                if (RecipientJson.record(response.body()) == null)
                    return new Outcome<Integer>(null, "INVALID_RESPONSE", response.code());
                saved++;
            }
            return ok(saved);
        });
    }

    public void setSelected(String subjectId, EmailRecipient recipient, Result<Boolean> result) {
        JsonObject body = new JsonObject();
        body.addProperty("is_selected", recipient.isSelected());
        run(result, service -> {
            Response<JsonObject> response = service.updateEmailRecipient(subjectId,
                    recipient.getEmailId(), body).execute();
            return response.isSuccessful() ? ok(Boolean.TRUE) : fail(response);
        });
    }

    public void delete(String subjectId, int emailId, Result<Boolean> result) {
        run(result, service -> {
            Response<Void> response = service.deleteEmailRecipient(subjectId, emailId).execute();
            return response.isSuccessful() ? ok(Boolean.TRUE) : fail(response);
        });
    }

    private interface Call<T> { Outcome<T> run(SyncApiService service) throws Exception; }

    private static final class Outcome<T> {
        final T value; final String code; final int status;
        Outcome(T value, String code, int status) { this.value = value; this.code = code; this.status = status; }
    }

    private static <T> Outcome<T> ok(T value) { return new Outcome<>(value, null, 200); }

    private static <T> Outcome<T> fail(Response<?> response) {
        return new Outcome<>(null, ApiError.code(response), response.code());
    }

    private <T> void run(Result<T> result, Call<T> call) {
        WORKER.execute(() -> {
            try {
                SyncApiFactory.initialize(context);
                Outcome<T> outcome = call.run(SyncApiFactory.createService(prefs));
                if (outcome.code == null) result.onSuccess(outcome.value);
                else result.onError(outcome.code, outcome.status);
            } catch (Exception error) {
                Log.w(TAG, "Recipient request failed", error);
                result.onError("NETWORK_ERROR", 0);
            }
        });
    }
}
