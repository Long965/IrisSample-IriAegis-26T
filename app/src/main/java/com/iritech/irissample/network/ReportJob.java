package com.iritech.irissample.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Reads the send-report 202 reply and GET /jobs/{id} status per the API contract. */
public final class ReportJob {
    public enum State { PENDING, DONE, FAILED }

    private ReportJob() {}

    /** job_id from the 202 body, or "" when missing. */
    public static String jobId(JsonObject body) {
        return text(body, "job_id");
    }

    public static boolean delivered(JsonObject job, int expected) {
        if (expected <= 0 || state(job) != State.DONE || !job.has("result")
                || !job.get("result").isJsonObject()) return false;
        JsonObject result = job.getAsJsonObject("result");
        return "sent".equals(text(result, "smtp_status"))
                && Integer.toString(expected).equals(text(result, "sent_count"))
                && Integer.toString(expected).equals(text(result, "recipient_count"));
    }

    public static State state(JsonObject job) {
        switch (text(job, "status")) {
            case "finished":
                return State.DONE;
            case "failed":
            case "stopped":
            case "canceled":
                return State.FAILED;
            default:
                return State.PENDING;
        }
    }

    /** "dd/MM/yyyy" (as the app stores dates) to "yyyy-MM-dd"; null when not in that form. */
    public static String isoDate(String date) {
        if (date != null && date.matches("\\d{2}/\\d{2}/\\d{4}")) {
            return date.substring(6) + "-" + date.substring(3, 5) + "-" + date.substring(0, 2);
        }
        return date != null && date.matches("\\d{4}-\\d{2}-\\d{2}") ? date : null;
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString().trim() : "";
    }
}
