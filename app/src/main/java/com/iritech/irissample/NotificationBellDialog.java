package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * In-app notification bell dialog: groups items into "Hôm nay" and "Trước đó",
 * supports marking individual items read or marking all read, and keeps read state
 * completely independent of live pending approval counts.
 */
final class NotificationBellDialog {
    interface OnOpenItem {
        void open(AppNotificationStore.NotificationItem item);
    }

    private NotificationBellDialog() {}

    static void show(Activity activity, String recipientKey, Runnable onBadgeChanged, OnOpenItem onOpen) {
        if (activity == null || activity.isFinishing() || recipientKey == null || recipientKey.isEmpty()) {
            return;
        }
        List<AppNotificationStore.NotificationItem> all =
                AppNotificationStore.listForRecipient(activity, recipientKey);
        int unread = AppNotificationStore.unreadCount(activity, recipientKey);
        long nowMs = System.currentTimeMillis();

        List<AppNotificationStore.NotificationItem> today = new ArrayList<>();
        List<AppNotificationStore.NotificationItem> earlier = new ArrayList<>();
        for (AppNotificationStore.NotificationItem item : all) {
            if (AppNotificationStore.isTodayVietnam(item.createdAtMs, nowMs)) today.add(item);
            else earlier.add(item);
        }

        ScrollView scroll = new ScrollView(activity);
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = FeatureUi.dp(activity, 16);
        container.setPadding(pad, FeatureUi.dp(activity, 8), pad, pad);
        scroll.addView(container);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(unread > 0 ? "Thông báo (" + unread + " chưa đọc)" : "Thông báo")
                .setView(scroll)
                .setNegativeButton("Đóng", null);

        if (unread > 0) {
            builder.setPositiveButton("Đọc tất cả", (d, w) -> {
                AppNotificationStore.markAllRead(activity, recipientKey);
                if (onBadgeChanged != null) onBadgeChanged.run();
            });
        }

        AlertDialog dialog = builder.create();

        if (all.isEmpty()) {
            TextView empty = new TextView(activity);
            empty.setText("Chưa có thông báo nào.");
            empty.setTextSize(14f);
            empty.setTextColor(ContextCompat.getColor(activity, R.color.home_muted));
            empty.setPadding(0, FeatureUi.dp(activity, 12), 0, FeatureUi.dp(activity, 12));
            container.addView(empty);
        } else {
            if (!today.isEmpty()) {
                addSectionHeader(activity, container, "Hôm nay");
                for (AppNotificationStore.NotificationItem item : today) {
                    addRow(activity, container, item, recipientKey, dialog, onBadgeChanged, onOpen);
                }
            }
            if (!earlier.isEmpty()) {
                addSectionHeader(activity, container, "Trước đó");
                for (AppNotificationStore.NotificationItem item : earlier) {
                    addRow(activity, container, item, recipientKey, dialog, onBadgeChanged, onOpen);
                }
            }
        }

        dialog.show();
    }

    private static void addSectionHeader(Activity activity, LinearLayout parent, String label) {
        TextView header = new TextView(activity);
        header.setText(label);
        header.setTextSize(12f);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextColor(ContextCompat.getColor(activity, R.color.home_muted));
        header.setPadding(0, FeatureUi.dp(activity, 10), 0, FeatureUi.dp(activity, 6));
        parent.addView(header);
    }

    private static void addRow(Activity activity, LinearLayout parent,
                               AppNotificationStore.NotificationItem item,
                               String recipientKey, AlertDialog dialog,
                               Runnable onBadgeChanged, OnOpenItem onOpen) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setMinimumHeight(FeatureUi.dp(activity, 48));
        row.setGravity(Gravity.CENTER_VERTICAL);
        int vPad = FeatureUi.dp(activity, 10);
        int hPad = FeatureUi.dp(activity, 8);
        row.setPadding(hPad, vPad, hPad, vPad);
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(activity);
        title.setText(item.title);
        title.setTextSize(14f);
        title.setTypeface(item.read ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        title.setTextColor(ContextCompat.getColor(activity, R.color.home_ink));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        top.addView(title, titleParams);

        TextView badge = new TextView(activity);
        badge.setText(item.read ? "Đã đọc" : "● Mới");
        badge.setTextSize(11f);
        badge.setTypeface(item.read ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        badge.setTextColor(ContextCompat.getColor(activity,
                item.read ? R.color.home_muted : R.color.home_accent));
        top.addView(badge);

        row.addView(top);

        if (!item.body.isEmpty()) {
            TextView body = new TextView(activity);
            body.setText(item.body);
            body.setTextSize(13f);
            body.setTextColor(ContextCompat.getColor(activity, R.color.home_muted));
            body.setPadding(0, FeatureUi.dp(activity, 3), 0, 0);
            row.addView(body);
        }

        row.setOnClickListener(v -> {
            AppNotificationStore.markRead(activity, recipientKey, item.eventId);
            if (onBadgeChanged != null) onBadgeChanged.run();
            dialog.dismiss();
            if (onOpen != null) onOpen.open(item);
        });

        parent.addView(row);

        View divider = new View(activity);
        divider.setBackgroundColor(ContextCompat.getColor(activity, R.color.colorDivider));
        parent.addView(divider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, FeatureUi.dp(activity, 1)));
    }
}
