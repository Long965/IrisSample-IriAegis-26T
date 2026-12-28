package com.iritech.irissample;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Per-recipient in-app notification store.
 * Unread count is strictly scoped to a recipient and completely independent
 * of live pending face-review counts.
 */
public final class AppNotificationStore {
    static final String TYPE_FACE_REQUEST = "FACE_REQUEST";
    static final String TYPE_FACE_STATUS = "FACE_STATUS";

    private static final String PREFS = "app_notifications_store";
    private static final int MAX_ITEMS = 50;
    private static final TimeZone VIETNAM = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

    public static final class NotificationItem {
        public final String eventId;
        public final String type;
        public final String title;
        public final String body;
        public final String subjectId;
        public final long createdAtMs;
        public final boolean read;

        public NotificationItem(String eventId, String type, String title, String body,
                                String subjectId, long createdAtMs, boolean read) {
            this.eventId = eventId == null ? "" : eventId;
            this.type = type == null ? "" : type;
            this.title = title == null ? "" : title;
            this.body = body == null ? "" : body;
            this.subjectId = subjectId;
            this.createdAtMs = createdAtMs;
            this.read = read;
        }

        NotificationItem withRead(boolean value) {
            return new NotificationItem(eventId, type, title, body, subjectId, createdAtMs, value);
        }

        JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("event_id", eventId);
            obj.put("type", type);
            obj.put("title", title);
            obj.put("body", body);
            if (subjectId != null) obj.put("subject_id", subjectId);
            obj.put("created_at", createdAtMs);
            obj.put("read", read);
            return obj;
        }

        static NotificationItem fromJson(JSONObject obj) {
            if (obj == null) return null;
            String eventId = obj.optString("event_id", "").trim();
            if (eventId.isEmpty()) return null;
            String subjectId = obj.isNull("subject_id") ? null : obj.optString("subject_id", null);
            return new NotificationItem(
                    eventId,
                    obj.optString("type", ""),
                    obj.optString("title", ""),
                    obj.optString("body", ""),
                    subjectId,
                    obj.optLong("created_at", 0L),
                    obj.optBoolean("read", false));
        }
    }

    private AppNotificationStore() {}

    public static String recipientKey(String role, String accountId, String serverUrl) {
        String r = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        String a = accountId == null ? "" : accountId.trim().toLowerCase(Locale.ROOT);
        String s = serverUrl == null ? "" : serverUrl.trim().toLowerCase(Locale.ROOT);
        if (r.isEmpty() || a.isEmpty()) return "";
        return r + "|" + a + "|" + s;
    }

    /** Records an event only if eventId does not already exist for this recipient. */
    public static synchronized boolean recordIfNew(Context context, String recipientKey, NotificationItem item) {
        if (context == null || recipientKey == null || recipientKey.isEmpty()
                || item == null || item.eventId.isEmpty()) {
            return false;
        }
        List<NotificationItem> list = load(context, recipientKey);
        for (NotificationItem existing : list) {
            if (item.eventId.equals(existing.eventId)) return false;
        }
        list.add(0, item);
        if (list.size() > MAX_ITEMS) {
            list = new ArrayList<>(list.subList(0, MAX_ITEMS));
        }
        save(context, recipientKey, list);
        return true;
    }

    public static synchronized List<NotificationItem> listForRecipient(Context context, String recipientKey) {
        if (context == null || recipientKey == null || recipientKey.isEmpty()) {
            return Collections.emptyList();
        }
        List<NotificationItem> list = load(context, recipientKey);
        Collections.sort(list, (a, b) -> Long.compare(b.createdAtMs, a.createdAtMs));
        return list;
    }

    public static synchronized int unreadCount(Context context, String recipientKey) {
        if (context == null || recipientKey == null || recipientKey.isEmpty()) return 0;
        int count = 0;
        for (NotificationItem item : load(context, recipientKey)) {
            if (!item.read) count++;
        }
        return count;
    }

    public static synchronized boolean markRead(Context context, String recipientKey, String eventId) {
        if (context == null || recipientKey == null || recipientKey.isEmpty()
                || eventId == null || eventId.isEmpty()) {
            return false;
        }
        List<NotificationItem> list = load(context, recipientKey);
        boolean changed = false;
        for (int i = 0; i < list.size(); i++) {
            NotificationItem item = list.get(i);
            if (eventId.equals(item.eventId) && !item.read) {
                list.set(i, item.withRead(true));
                changed = true;
            }
        }
        if (changed) save(context, recipientKey, list);
        return changed;
    }

    public static synchronized int markAllRead(Context context, String recipientKey) {
        if (context == null || recipientKey == null || recipientKey.isEmpty()) return 0;
        List<NotificationItem> list = load(context, recipientKey);
        int marked = 0;
        for (int i = 0; i < list.size(); i++) {
            NotificationItem item = list.get(i);
            if (!item.read) {
                list.set(i, item.withRead(true));
                marked++;
            }
        }
        if (marked > 0) save(context, recipientKey, list);
        return marked;
    }

    public static boolean isTodayVietnam(long timestampMs, long nowMs) {
        if (timestampMs <= 0 || nowMs <= 0) return false;
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        fmt.setTimeZone(VIETNAM);
        return fmt.format(new Date(timestampMs)).equals(fmt.format(new Date(nowMs)));
    }

    /** Clears system-tray notifications on logout / account switch so stale alerts cannot be opened. */
    public static void cancelSystemNotifications(Context context) {
        if (context == null) return;
        try {
            NotificationManager manager = (NotificationManager) context.getApplicationContext()
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.cancelAll();
        } catch (RuntimeException ignored) {
            // Safe no-op in headless/restricted contexts.
        }
    }

    private static List<NotificationItem> load(Context context, String recipientKey) {
        List<NotificationItem> result = new ArrayList<>();
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString("items_" + recipientKey, null);
        if (raw == null || raw.isEmpty()) return result;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                NotificationItem item = NotificationItem.fromJson(arr.optJSONObject(i));
                if (item != null) result.add(item);
            }
        } catch (JSONException ignored) {
            // Ignore malformed storage rather than crashing UI.
        }
        return result;
    }

    private static void save(Context context, String recipientKey, List<NotificationItem> list) {
        JSONArray arr = new JSONArray();
        for (NotificationItem item : list) {
            try {
                arr.put(item.toJson());
            } catch (JSONException ignored) { }
        }
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString("items_" + recipientKey, arr.toString())
                .apply();
    }
}
