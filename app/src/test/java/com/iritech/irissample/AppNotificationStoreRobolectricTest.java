package com.iritech.irissample;

import android.content.Context;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AppNotificationStoreRobolectricTest {
    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("app_notifications_store", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @After public void tearDown() {
        context.getSharedPreferences("app_notifications_store", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void yesterdayUnreadRemainsUnreadAndGroupsSeparatelyFromToday() {
        String key = AppNotificationStore.recipientKey("ADMIN", "teacher@example.invalid", "https://api.example/");
        long now = System.currentTimeMillis();
        long yesterday = now - 26L * 60L * 60L * 1000L;

        assertTrue(AppNotificationStore.recordIfNew(context, key,
                new AppNotificationStore.NotificationItem("ev-old", AppNotificationStore.TYPE_FACE_REQUEST,
                        "Yêu cầu hôm qua", "Môn A · SV1", "SUB1", yesterday, false)));
        assertTrue(AppNotificationStore.recordIfNew(context, key,
                new AppNotificationStore.NotificationItem("ev-new", AppNotificationStore.TYPE_FACE_REQUEST,
                        "Yêu cầu hôm nay", "Môn A · SV2", "SUB1", now, false)));
        // Duplicate event ID must be ignored.
        assertFalse(AppNotificationStore.recordIfNew(context, key,
                new AppNotificationStore.NotificationItem("ev-new", AppNotificationStore.TYPE_FACE_REQUEST,
                        "Trùng", "Môn A · SV2", "SUB1", now + 1000L, false)));

        assertEquals(2, AppNotificationStore.unreadCount(context, key));
        assertTrue(AppNotificationStore.isTodayVietnam(now, now));
        assertFalse(AppNotificationStore.isTodayVietnam(yesterday, now));

        assertTrue(AppNotificationStore.markRead(context, key, "ev-new"));
        assertEquals(1, AppNotificationStore.unreadCount(context, key));

        // Yesterday's item must still be unread after reading today's item.
        List<AppNotificationStore.NotificationItem> items = AppNotificationStore.listForRecipient(context, key);
        assertEquals(2, items.size());
        assertTrue(items.get(0).read);
        assertFalse(items.get(1).read);

        assertEquals(1, AppNotificationStore.markAllRead(context, key));
        assertEquals(0, AppNotificationStore.unreadCount(context, key));
    }

    @Test public void recipientsAreStrictlyIsolatedAcrossAccounts() {
        String teacherA = AppNotificationStore.recipientKey("ADMIN", "a@example.invalid", "https://api.example/");
        String teacherB = AppNotificationStore.recipientKey("ADMIN", "b@example.invalid", "https://api.example/");
        String student = AppNotificationStore.recipientKey("STUDENT", "SV001", "https://api.example/");

        AppNotificationStore.recordIfNew(context, teacherA,
                new AppNotificationStore.NotificationItem("ev-1", AppNotificationStore.TYPE_FACE_REQUEST,
                        "A", "Body", "SUB1", System.currentTimeMillis(), false));

        assertEquals(1, AppNotificationStore.unreadCount(context, teacherA));
        assertEquals(0, AppNotificationStore.unreadCount(context, teacherB));
        assertEquals(0, AppNotificationStore.unreadCount(context, student));
    }

    @Test public void homeFaceReviewNeverShowsZeroWhenLoadFails() {
        HomeFaceReviewTracker.State failed = new HomeFaceReviewTracker.State(
                true, false, 0, 2, Collections.emptyList());
        assertTrue(failed.hasErrorWithoutPending());
        assertFalse(failed.summaryText().contains("0"));
        assertTrue(failed.summaryText().contains("Chưa tải được"));

        HomeFaceReviewTracker.State oneSubject = new HomeFaceReviewTracker.State(
                true, false, 3, 0,
                Collections.singletonList(new HomeFaceReviewTracker.SubjectPending("C1", "Cơ sở dữ liệu", 3)));
        assertFalse(oneSubject.hasErrorWithoutPending());
        assertTrue(oneSubject.summaryText().contains("3 yêu cầu chờ duyệt"));
        assertTrue(oneSubject.summaryText().contains("Cơ sở dữ liệu"));
    }
}
