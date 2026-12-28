package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.widget.Toast;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;

/**
 * Loads pending face-review counts across the signed-in staff user's authorized subjects.
 * Deduplicates by request_id, never reports 0 on load error, and keeps pending counts
 * separate from notification unread counts.
 */
final class HomeFaceReviewTracker {
    static final class SubjectPending {
        final String subjectId;
        final String subjectName;
        final int count;

        SubjectPending(String subjectId, String subjectName, int count) {
            this.subjectId = subjectId;
            this.subjectName = subjectName;
            this.count = count;
        }
    }

    static final class State {
        final boolean visible;
        final boolean loading;
        final int totalPending;
        final int failedSubjects;
        final List<SubjectPending> subjects;

        State(boolean visible, boolean loading, int totalPending, int failedSubjects,
              List<SubjectPending> subjects) {
            this.visible = visible;
            this.loading = loading;
            this.totalPending = totalPending;
            this.failedSubjects = failedSubjects;
            this.subjects = subjects == null ? Collections.emptyList() : subjects;
        }

        boolean hasErrorWithoutPending() {
            return !loading && failedSubjects > 0 && totalPending == 0;
        }

        String summaryText() {
            if (loading) return "Đang kiểm tra yêu cầu chờ duyệt…";
            if (hasErrorWithoutPending()) return "Chưa tải được yêu cầu chờ duyệt. Chạm để thử lại.";
            if (totalPending == 0) return "Không có yêu cầu chờ duyệt";
            String base = totalPending + " yêu cầu chờ duyệt";
            if (subjects.size() == 1) {
                base += " · " + subjects.get(0).subjectName;
            } else if (subjects.size() > 1) {
                base += " ở " + subjects.size() + " môn học";
            }
            if (failedSubjects > 0) {
                base += " (chưa tải đủ " + failedSubjects + " môn)";
            }
            return base;
        }
    }

    interface Listener {
        void onState(State state);
    }

    interface NewNotificationListener {
        void onNewNotifications(int count);
    }

    private final List<Call> activeCalls = new ArrayList<>();
    private long generation;
    private State latest = new State(false, false, 0, 0, Collections.emptyList());

    State latest() { return latest; }

    void cancel() {
        generation++;
        for (Call call : activeCalls) {
            if (call != null) call.cancel();
        }
        activeCalls.clear();
    }

    void refresh(Context context, String role, String email, Listener listener, Runnable onNotificationsAdded) {
        refresh(context, role, email, false, listener,
                count -> { if (count > 0 && onNotificationsAdded != null) onNotificationsAdded.run(); });
    }

    void refresh(Context context, String role, String email, boolean silent,
                 Listener listener, NewNotificationListener onNotificationsAdded) {
        cancel();
        final long currentGen = generation;
        Context app = context.getApplicationContext();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(app);
        if (!prefs.isServerMode() || email == null || email.trim().isEmpty()
                || (!"SUPER_ADMIN".equals(role) && !"ADMIN".equals(role))) {
            latest = new State(false, false, 0, 0, Collections.emptyList());
            if (listener != null) listener.onState(latest);
            return;
        }

        DatabaseHelper db = DatabaseHelper.getInstance(app);
        Map<String, String> scopedSubjects = loadScopedSubjects(db, role, email);
        if (scopedSubjects.isEmpty()) {
            latest = new State(false, false, 0, 0, Collections.emptyList());
            if (listener != null) listener.onState(latest);
            return;
        }

        if (!silent) {
            latest = new State(true, true, 0, 0, Collections.emptyList());
            if (listener != null) listener.onState(latest);
        }

        final int totalSubjects = scopedSubjects.size();
        final AtomicInteger remaining = new AtomicInteger(totalSubjects);
        final Set<String> seenRequestIds = new HashSet<>();
        final List<SubjectPending> pendingSubjects = new ArrayList<>();
        final AtomicInteger failedCount = new AtomicInteger(0);
        final AtomicInteger newlyAdded = new AtomicInteger(0);
        final String recipientKey = AppNotificationStore.recipientKey(role, email, prefs.getServerUrl());
        final long nowMs = System.currentTimeMillis();

        for (Map.Entry<String, String> entry : scopedSubjects.entrySet()) {
            final String subjectId = entry.getKey();
            final String subjectName = entry.getValue();
            Call call = TermApi.request(app, subjectId, "face-requests", null, (data, error) -> {
                if (currentGen != generation) return;
                if (error != null || data == null || data.optJSONArray("items") == null) {
                    failedCount.incrementAndGet();
                } else {
                    JSONArray items = data.optJSONArray("items");
                    int subjectCount = 0;
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject row = items.optJSONObject(i);
                        if (row == null) continue;
                        String requestId = row.optString("request_id", "").trim();
                        if (requestId.isEmpty()) continue;
                        if (seenRequestIds.add(requestId)) {
                            subjectCount++;
                            String studentName = row.optString("full_name", "").trim();
                            String studentId = row.optString("student_id", "").trim();
                            String who = !studentName.isEmpty() ? studentName : studentId;
                            AppNotificationStore.NotificationItem notif = new AppNotificationStore.NotificationItem(
                                    "face_req:" + requestId,
                                    AppNotificationStore.TYPE_FACE_REQUEST,
                                    "Yêu cầu duyệt khuôn mặt",
                                    subjectName + (who.isEmpty() ? "" : " · " + who),
                                    subjectId,
                                    nowMs,
                                    false);
                            if (AppNotificationStore.recordIfNew(app, recipientKey, notif)) {
                                newlyAdded.incrementAndGet();
                            }
                        }
                    }
                    if (subjectCount > 0) {
                        pendingSubjects.add(new SubjectPending(subjectId, subjectName, subjectCount));
                    }
                }
                if (remaining.decrementAndGet() == 0 && currentGen == generation) {
                    int addedTotal = newlyAdded.get();
                    if (addedTotal > 0 && onNotificationsAdded != null) {
                        onNotificationsAdded.onNewNotifications(addedTotal);
                    }
                    if (!silent || failedCount.get() < totalSubjects) {
                        latest = new State(true, false, seenRequestIds.size(), failedCount.get(),
                                new ArrayList<>(pendingSubjects));
                        if (listener != null) listener.onState(latest);
                    }
                }
            });
            if (call != null) activeCalls.add(call);
        }
    }

    static Map<String, String> loadScopedSubjects(DatabaseHelper db, String role, String email) {
        Map<String, String> result = new LinkedHashMap<>();
        if (db == null || email == null) return result;
        Cursor cursor = null;
        try {
            if ("SUPER_ADMIN".equals(role)) {
                cursor = db.getAllSubjectsWithInstructor();
            } else if ("ADMIN".equals(role)) {
                String adminId = db.getAdminIdByEmail(email);
                if (adminId != null && !adminId.isEmpty()) {
                    cursor = db.getSubjectsByInstructor(adminId);
                }
            }
            if (cursor != null && cursor.moveToFirst()) {
                int idIdx = cursor.getColumnIndex(DatabaseHelper.COL_SUBJECT_ID);
                int nameIdx = cursor.getColumnIndex(DatabaseHelper.COL_SUBJECT_NAME);
                if (idIdx >= 0 && nameIdx >= 0) {
                    do {
                        String id = cursor.getString(idIdx);
                        String name = cursor.getString(nameIdx);
                        if (id != null && !id.trim().isEmpty()) {
                            result.put(id, name == null || name.trim().isEmpty() ? id : name);
                        }
                    } while (cursor.moveToNext());
                }
            }
        } catch (RuntimeException ignored) {
            // Keep partial/empty map rather than crashing Home.
        } finally {
            if (cursor != null) cursor.close();
        }
        return result;
    }

    static void open(Activity activity, State state, HomeAttention.Navigator navigator, Runnable retry) {
        if (activity == null || activity.isFinishing() || state == null) return;
        if (state.loading) return;
        if (state.hasErrorWithoutPending()) {
            if (retry != null) retry.run();
            return;
        }
        if (state.subjects.isEmpty()) {
            AppNotice.makeText(activity, "Hiện không có yêu cầu duyệt khuôn mặt nào.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (state.subjects.size() == 1) {
            SubjectPending only = state.subjects.get(0);
            if (TermApi.allowed(activity, only.subjectId, false)) {
                Intent intent = TermApi.intent(activity, only.subjectId, false);
                navigator.open(intent);
            }
            return;
        }
        String[] labels = new String[state.subjects.size()];
        for (int i = 0; i < state.subjects.size(); i++) {
            SubjectPending item = state.subjects.get(i);
            labels[i] = item.subjectName + " (" + item.count + ")";
        }
        new AlertDialog.Builder(activity)
                .setTitle("Chọn môn duyệt khuôn mặt")
                .setItems(labels, (dialog, which) -> {
                    SubjectPending chosen = state.subjects.get(which);
                    if (TermApi.allowed(activity, chosen.subjectId, false)) {
                        navigator.open(TermApi.intent(activity, chosen.subjectId, false));
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }
}
