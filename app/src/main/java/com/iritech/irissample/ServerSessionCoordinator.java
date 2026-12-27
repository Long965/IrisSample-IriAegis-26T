package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import com.iritech.irissample.auth.MeResponse;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.data.SQLiteSyncRepository;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;

/** Serializes session publication with every server sync. No old outbox crosses identities. */
final class ServerSessionCoordinator {
    interface CurrentAttempt { boolean isCurrent(); }
    private ServerSessionCoordinator() { }

    private static boolean needsUpload(Context context, AndroidSyncPrefs prefs) {
        SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
        if (repo.getPendingCount() > 0 || repo.getFailedCount() > 0) return true;
        if (!prefs.isFaceSyncPrepared() || !prefs.isPhotoSyncPrepared()) {
            try (Cursor c = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT 1 FROM students WHERE embedding IS NOT NULL OR photo_path IS NOT NULL LIMIT 1", null)) {
                return c.moveToFirst();
            }
        }
        return false;
    }

    private static int unsent(SQLiteSyncRepository repo) {
        return repo.getPendingCount() + repo.getFailedCount();
    }

    private static void drain(Context context, AndroidSyncPrefs prefs, String failureMessage) {
        if (!needsUpload(context, prefs)) return;
        if (prefs.getAuthToken().isEmpty()) throw new IllegalStateException(failureMessage);
        SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
        repo.retryFailedChanges();
        if (!SyncWorkScheduler.syncNow(context).isSuccess()
                || needsUpload(context, prefs)) {
            throw new IllegalStateException(failureMessage);
        }
    }

    /** Lượt đăng nhập hết hiệu lực giữa chừng: chỉ dùng để hủy giao dịch, không ra khỏi login(). */
    private static final class StaleAttempt extends RuntimeException { }

    /** @return false nếu lượt đăng nhập đã hết hiệu lực (ví dụ vừa đổi máy chủ) nên không mở phiên nào */
    static boolean login(Context context, MeResponse.AdminInfo admin, String password,
                         String access, String refresh, CurrentAttempt current) {
        synchronized (SyncWorkScheduler.class) {
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            String previous = prefs.getServerAccountId();
            boolean reset = previous != null && !previous.equals(admin.adminId)
                    || prefs.isScopeInvalid() || prefs.isAccountTransitionPending();
            if (reset && !prefs.isAccountTransitionPending()) {
                drain(context, prefs, "Hãy đăng nhập tài khoản cũ và đồng bộ hết dữ liệu trước khi đổi tài khoản.");
            }
            if (!current.isCurrent()) return false;
            String oldScope = prefs.getScopeSignature();
            boolean oldInvalid = prefs.isScopeInvalid();
            String oldAccess = prefs.getAuthToken(), oldRefresh = prefs.getRefreshToken();
            boolean oldAuto = prefs.isAutoSyncEnabled();
            if (reset) prefs.setAccountTransitionPending(true);
            try {
                helper.applyRemote(() -> {
                    if (reset) {
                        SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
                        if (repo.getPendingCount() != 0 || repo.getFailedCount() != 0)
                            throw new IllegalStateException("Còn dữ liệu chưa đồng bộ.");
                        helper.clearServerCache();
                        prefs.setServerAccountId(null);
                        prefs.setScopeInvalid(false);
                    }
                    ServerLoginCache.save(helper, prefs, admin, password);
                    // Băm mật khẩu ở trên khá lâu, đủ để người dùng đổi máy chủ: kiểm tra lại ngay trước khi ghi token.
                    if (!current.isCurrent()) throw new StaleAttempt();
                    if (!prefs.saveServerLogin(access, refresh, admin.adminId))
                        throw new IllegalStateException("Không thể lưu phiên đăng nhập. Vui lòng thử lại.");
                    android.content.ContentValues identity = new android.content.ContentValues();
                    identity.put("meta_key", "server_account_id");
                    identity.put("meta_value", admin.adminId);
                    helper.getWritableDatabase().insertWithOnConflict("sync_meta", null, identity,
                            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
                });
                SyncApiFactory.clearCache();
                if (reset) {
                    prefs.setScopeSignature(null);
                    prefs.setLastSeq(0);
                    prefs.setLastSyncTime(0);
                    AccessPolicy.clearSession(context);
                    SyncApiFactory.clearCache();
                    prefs.setAccountTransitionPending(false);
                }
            } catch (RuntimeException failure) {
                boolean stale = failure instanceof StaleAttempt;
                // Lượt cũ chưa ghi token nào; khôi phục ở đây sẽ gắn token máy chủ cũ vào địa chỉ vừa đổi.
                if (!stale) prefs.restoreServerSession(oldAccess, oldRefresh, previous, oldAuto);
                SyncApiFactory.clearCache();
                if (reset) {
                    prefs.setServerAccountId(previous);
                    prefs.setScopeSignature(oldScope);
                    prefs.setScopeInvalid(oldInvalid);
                    prefs.setAccountTransitionPending(false);
                }
                if (stale) return false;
                throw failure;
            }
            return true;
        }
    }

    /** Còn thay đổi chưa lên được máy chủ; người dùng quyết định thử lại hay vẫn đăng xuất. */
    static final class UnsentChanges extends IllegalStateException {
        final int count;
        UnsentChanges(int count) {
            super("Đồng bộ chưa hoàn tất: còn " + count + " thay đổi chưa gửi lên máy chủ. Dữ liệu được giữ nguyên.");
            this.count = count;
        }
    }

    static void logout(Context context) {
        logout(context, false);
    }

    /**
     * Đăng xuất không xóa dữ liệu, nên chỉ hàng đợi gửi mới có quyền chặn. Trước đây cờ "đã chuẩn bị
     * ảnh/khuôn mặt" cũng chặn: máy chủ không hỗ trợ đồng bộ ảnh thì cờ đó không bao giờ bật
     * và giảng viên kẹt mãi trong phiên.
     *
     * @param keepUnsent người dùng đã đồng ý đăng xuất khi còn thay đổi chưa gửi; chúng vẫn nằm trên máy
     *                   và sẽ gửi tiếp khi đăng nhập lại đúng tài khoản này
     */
    static void logout(Context context, boolean keepUnsent) {
        synchronized (SyncWorkScheduler.class) {
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            if (prefs.isServerMode()) {
                String token = prefs.getAuthToken();
                boolean hasSession = token != null && !token.trim().isEmpty();
                SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
                if (hasSession && !keepUnsent && unsent(repo) > 0) {
                    repo.retryFailedChanges();
                    SyncWorkScheduler.syncNow(context);
                    int left = unsent(repo);
                    if (left > 0) throw new UnsentChanges(left);
                }
                prefs.setAutoSyncEnabled(false);
                prefs.clearAuthSession();
                SyncApiFactory.clearCache();
                SyncWorkScheduler.cancelAllSync(context);
            }
            AccessPolicy.clearSession(context);
            NextClassWidget.signedOut(context);
            // Nhắc lịch ghi tên môn của giảng viên; không để lại cho sinh viên dùng chung máy nhìn thấy.
            androidx.core.app.NotificationManagerCompat.from(context).cancelAll();
        }
    }
}
