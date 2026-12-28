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
    private static final class StaleAttempt extends RuntimeException { }
    private ServerSessionCoordinator() { }

    /** Ảnh/khuôn mặt trên máy mà máy chủ chưa từng xác nhận đã có. */
    private static boolean hasUnverifiedMedia(Context context, AndroidSyncPrefs prefs) {
        android.database.sqlite.SQLiteDatabase db = DatabaseHelper.getInstance(context).getReadableDatabase();
        // Legacy sync preparation cannot prove that an isolated R50 or MBF512 vector was uploaded.
        boolean r50 = android.database.DatabaseUtils.longForQuery(db,
                "SELECT count(*) FROM sqlite_master WHERE type='table' AND name='face_embeddings_r50'", null) > 0;
        String isolated = "(s.embedding_512 IS NOT NULL" + (r50
                ? " OR EXISTS (SELECT 1 FROM face_embeddings_r50 r WHERE r.user_type='students' AND r.entity_id=s.student_id)"
                : "") + ") AND NULLIF(s.photo_path,'') IS NULL AND s.embedding IS NULL";
        String legacy = prefs.isFaceSyncPrepared() && prefs.isPhotoSyncPrepared()
                ? "" : " OR s.embedding IS NOT NULL OR NULLIF(s.photo_path,'') IS NOT NULL";
        try (Cursor c = db.rawQuery("SELECT 1 FROM students s WHERE s.deleted_at IS NULL AND (("
                + isolated + ")" + legacy + ") LIMIT 1", null)) {
            return c.moveToFirst();
        }
    }

    private static int unsent(SQLiteSyncRepository repo) {
        return repo.getPendingCount() + repo.getFailedCount();
    }

    /** Gửi hết hàng đợi bằng phiên đang lưu trong prefs; còn sót thì báo rõ tài khoản và số lượng. */
    private static void drain(Context context, AndroidSyncPrefs prefs, String owner, boolean sameAccount,
                              boolean discardUnverifiedMedia) {
        SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
        boolean checkMedia = !discardUnverifiedMedia && hasUnverifiedMedia(context, prefs);
        if (unsent(repo) == 0 && !checkMedia) return;
        String token = prefs.getAuthToken();
        if (token != null && !token.trim().isEmpty()) {
            repo.retryFailedChanges();
            SyncWorkScheduler.syncNow(context);
        }
        int left = unsent(repo);
        if (left > 0) throw new SwitchBlocked(owner, sameAccount, left);
        // Máy chủ không hỗ trợ đối soát ảnh/khuôn mặt thì cờ không bao giờ bật, đồng bộ thêm cũng vô ích.
        // Chuyển tài khoản xóa bản trên máy nên để người dùng quyết định.
        if (checkMedia && hasUnverifiedMedia(context, prefs)) throw new UnverifiedMedia();
    }

    private static String accountEmail(DatabaseHelper helper, String adminId) {
        if (adminId == null) return null;
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT email FROM admin WHERE admin_id=?", new String[]{adminId})) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }

    /** Hàng đợi của tài khoản cũ chưa gửi hết nên chưa được thay dữ liệu trên máy. */
    static final class SwitchBlocked extends IllegalStateException {
        SwitchBlocked(String owner, boolean sameAccount, int count) {
            super(sameAccount
                    ? "Còn " + count + " thay đổi chưa gửi được lên máy chủ. Hãy kiểm tra mạng rồi thử lại; dữ liệu được giữ nguyên."
                    : "Máy này còn " + count + " thay đổi chưa gửi của "
                    + (owner == null ? "tài khoản đã đăng nhập trước đó" : "tài khoản " + owner)
                    + ". Hãy đăng nhập tài khoản đó và đồng bộ trước; dữ liệu được giữ nguyên.");
        }
    }

    /** Không còn gì chờ gửi, nhưng máy chủ chưa xác nhận đã có ảnh/khuôn mặt đang lưu trên máy. */
    static final class UnverifiedMedia extends IllegalStateException {
        UnverifiedMedia() { super("Máy chủ chưa xác nhận đã có ảnh và khuôn mặt lưu trên máy này."); }
    }

    static boolean login(Context context, MeResponse.AdminInfo admin, String password,
                      String access, String refresh, CurrentAttempt current) {
        return login(context, admin, password, access, refresh, current, false);
    }

    /**
     * @param discardUnverifiedMedia người dùng đã đồng ý xóa khỏi máy ảnh/khuôn mặt mà máy chủ chưa xác nhận;
     *                               thay đổi còn trong hàng đợi vẫn luôn chặn việc chuyển tài khoản
     */
    static boolean login(Context context, MeResponse.AdminInfo admin, String password,
                      String access, String refresh, CurrentAttempt current,
                      boolean discardUnverifiedMedia) {
        synchronized (SyncWorkScheduler.class) {
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            String previous = prefs.getServerAccountId();
            boolean reset = previous != null && !previous.equals(admin.adminId)
                    || prefs.isScopeInvalid() || prefs.isAccountTransitionPending();
            String originalUrl = prefs.getServerUrl();
            if (!current.isCurrent()) return false;
            String oldAccess = prefs.getAuthToken(), oldRefresh = prefs.getRefreshToken();
            boolean oldAuto = prefs.isAutoSyncEnabled();
            if (reset && !prefs.isAccountTransitionPending()) {
                boolean sameAccount = admin.adminId.equals(previous);
                try {
                    // Chính tài khoản này đang giữ hàng đợi: dùng phiên vừa xác thực để gửi, vì phiên cũ có thể đã mất.
                    if (sameAccount) {
                        if (!prefs.saveServerLogin(access, refresh, admin.adminId))
                            throw new IllegalStateException("Không thể lưu phiên đăng nhập. Vui lòng thử lại.");
                        SyncApiFactory.clearCache();
                    }
                    drain(context, prefs, accountEmail(helper, previous), sameAccount, discardUnverifiedMedia);
                } catch (RuntimeException failure) {
                    if (sameAccount) {
                        if (originalUrl.equals(prefs.getServerUrl())) prefs.restoreServerSession(oldAccess, oldRefresh, previous, oldAuto);
                        SyncApiFactory.clearCache();
                    }
                    throw failure;
                }
            }
            if (!current.isCurrent()) {
                if (admin.adminId.equals(previous) && reset) {
                    if (originalUrl.equals(prefs.getServerUrl())) prefs.restoreServerSession(oldAccess, oldRefresh, previous, oldAuto);
                    SyncApiFactory.clearCache();
                }
                return false;
            }
            if (!admin.adminId.equals(previous)) {
                // Lượt gửi có thể vừa làm mới token của tài khoản cũ; nếu phải hoàn tác thì trả lại bản mới nhất.
                oldAccess = prefs.getAuthToken();
                oldRefresh = prefs.getRefreshToken();
                oldAuto = prefs.isAutoSyncEnabled();
            }
            String oldScope = prefs.getScopeSignature();
            boolean oldInvalid = prefs.isScopeInvalid();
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
                if (originalUrl.equals(prefs.getServerUrl()) && (!stale || (reset && admin.adminId.equals(previous))))
                    prefs.restoreServerSession(oldAccess, oldRefresh, previous, oldAuto);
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
        logout(context, keepUnsent, () -> {});
    }

    static void logout(Context context, boolean keepUnsent, Runnable onSync) {
        synchronized (SyncWorkScheduler.class) {
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            if (prefs.isServerMode()) {
                String token = prefs.getAuthToken();
                boolean hasSession = token != null && !token.trim().isEmpty();
                SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
                if (hasSession && !keepUnsent && unsent(repo) > 0) {
                    onSync.run();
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
