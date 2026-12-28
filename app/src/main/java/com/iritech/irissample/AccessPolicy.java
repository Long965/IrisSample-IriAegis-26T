package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.widget.Toast;

/** Single source of truth for local application permissions. Unknown identities are denied. */
public final class AccessPolicy {
    enum Action {
        PROFILE, ADMIN_MANAGE, SUBJECT_LIST, SUBJECT_VIEW, SUBJECT_CREATE, SUBJECT_EDIT,
        STUDENT_GLOBAL_VIEW, STUDENT_VIEW, STUDENT_EDIT, STUDENT_IMPORT,
        STUDENT_UNENROLL, STUDENT_DELETE_GLOBAL, ATTENDANCE, BACKUP, DEMO, EMAIL_SEND
    }
    enum Decision { DENY, OWN_ONLY, ALLOW }

    private static volatile String signedInEmail;
    private static volatile long sessionRevision;
    private static final long SESSION_TTL_MS = 12L * 60 * 60 * 1000;

    private AccessPolicy() { }

    /** Set only after the login flow has verified credentials. */
    public static void signIn(String email) {
        synchronized (DatabaseWriteLock.class) {
            signedInEmail = email;
            sessionRevision++;
            ImageCache.clear();
        }
    }
    static void signIn(String email, String role, String adminId) { signIn(email); }
    public static void signOut() {
        synchronized (DatabaseWriteLock.class) {
            signedInEmail = null;
            sessionRevision++;
            ImageCache.clear();
        }
    }
    static String email() { return signedInEmail; }
    static long sessionRevision() { return sessionRevision; }

    static void saveSession(Context context) {
        if (signedInEmail == null) return;
        context.getSharedPreferences("login_session", Context.MODE_PRIVATE).edit()
                .putString("email", signedInEmail)
                .putLong("signed_in_at", System.currentTimeMillis()).apply();
    }

    static void restoreSession(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(
                "login_session", Context.MODE_PRIVATE);
        String email = prefs.getString("email", null);
        long signedInAt = prefs.getLong("signed_in_at", 0);
        long age = System.currentTimeMillis() - signedInAt;
        if (email != null && signedInAt > 0 && age >= 0 && age < SESSION_TTL_MS) {
            signIn(email);
        } else {
            signOut();
            prefs.edit().clear().apply();
        }
    }

    static void clearSession(Context context) {
        signOut();
        context.getSharedPreferences("login_session", Context.MODE_PRIVATE).edit().clear().apply();
    }

    static Decision decide(String role, Action action, boolean owned) {
        if (action == null || !"SUPER_ADMIN".equals(role) && !"ADMIN".equals(role)) return Decision.DENY;
        if (action == Action.EMAIL_SEND) return "SUPER_ADMIN".equals(role)
                ? Decision.ALLOW : Decision.DENY;
        if ("SUPER_ADMIN".equals(role)) return Decision.ALLOW;
        switch (action) {
            case PROFILE:
            case SUBJECT_LIST:
            case SUBJECT_CREATE:
            case STUDENT_GLOBAL_VIEW:
            case DEMO:
                return Decision.ALLOW;
            case SUBJECT_VIEW:
            case SUBJECT_EDIT:
            case STUDENT_VIEW:
            case STUDENT_EDIT:
            case STUDENT_IMPORT:
            case STUDENT_UNENROLL:
            case ATTENDANCE:
                return Decision.OWN_ONLY;
            default:
                return Decision.DENY;
        }
    }

    static boolean can(DatabaseHelper db, Action action, String subjectId) {
        String email = signedInEmail;
        if (email == null || db == null) return false;
        Decision decision = decide(db.getAdminRole(email), action, false);
        if (decision == Decision.ALLOW) return true;
        if (decision != Decision.OWN_ONLY || subjectId == null || subjectId.isEmpty()) return false;
        String adminId = db.getAdminIdByEmail(email);
        return adminId != null && db.isSubjectOwnedByAdmin(subjectId, adminId);
    }

    static boolean canEditStudent(DatabaseHelper db, String subjectId, String studentId) {
        if (studentId == null || studentId.trim().isEmpty()
                || !can(db, Action.STUDENT_EDIT, subjectId)) return false;
        try (Cursor student = db.getReadableDatabase().rawQuery(
                "SELECT deleted_at FROM students WHERE student_id = ?", new String[]{studentId})) {
            if (!student.moveToFirst()) return true;
            if (!student.isNull(0)) return false;
        }
        if ("SUPER_ADMIN".equals(db.getAdminRole(signedInEmail))) return true;
        try (Cursor enrolled = db.getReadableDatabase().rawQuery(
                "SELECT 1 FROM enrollments WHERE student_id = ? AND subject_id = ? AND enrollment_status='Enrolled'",
                new String[]{studentId, subjectId})) {
            return enrolled.moveToFirst();
        }
    }

    static boolean require(Activity activity, DatabaseHelper db, Action action, String subjectId) {
        if (can(db, action, subjectId)) return true;
        AppNotice.makeText(activity, "Không có quyền truy cập", Toast.LENGTH_SHORT).show();
        activity.finish();
        return false;
    }

    static boolean matchesIntentEmail(Intent intent) {
        String supplied = intent.getStringExtra("USER_EMAIL");
        return signedInEmail != null && signedInEmail.equals(supplied);
    }

    // Use Room's own connection inside its transaction; querying the legacy connection here can deadlock.
    private static String[] roomActor(Context context, androidx.sqlite.db.SupportSQLiteDatabase db) {
        com.iritech.irissample.sync.data.AndroidSyncPrefs prefs =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(context);
        String email = signedInEmail;
        if (email == null || prefs.isAccountTransitionPending() || prefs.isScopeInvalid()
                || prefs.isServerMode() && prefs.getAuthToken().isEmpty())
            throw new SecurityException("Phiên làm việc đã hết hiệu lực");
        try (Cursor actor = db.query("SELECT admin_id,role FROM admin WHERE email=?", new Object[]{email})) {
            if (actor.moveToFirst() && ("ADMIN".equals(actor.getString(1)) || "SUPER_ADMIN".equals(actor.getString(1))))
                return new String[]{actor.getString(0), actor.getString(1), email};
        }
        throw new SecurityException("Không có quyền thay đổi dữ liệu");
    }

    public static void requireStudentWrite(Context context, androidx.sqlite.db.SupportSQLiteDatabase db,
                                          String studentId, String subjectId, boolean enrollmentOnly) {
        String[] actor = roomActor(context, db);
        if (subjectId != null && !subjectId.isEmpty()) {
            try (Cursor subject = db.query("SELECT instructor_id FROM subjects WHERE subject_id=?", new Object[]{subjectId})) {
                if (!subject.moveToFirst()) throw new IllegalArgumentException("Môn học không tồn tại");
                if (!"SUPER_ADMIN".equals(actor[1]) && !actor[0].equals(subject.getString(0)))
                    throw new SecurityException("Môn học không thuộc phạm vi phụ trách");
            }
        }
        try (Cursor student = db.query("SELECT deleted_at FROM students WHERE student_id=?", new Object[]{studentId})) {
            boolean exists = student.moveToFirst();
            if (exists && !student.isNull(0)) throw new IllegalStateException("Hồ sơ sinh viên đã bị vô hiệu hóa");
            if ("SUPER_ADMIN".equals(actor[1])) return;
            if (enrollmentOnly && subjectId != null && !subjectId.isEmpty()) return;
            if (!exists && subjectId != null && !subjectId.isEmpty()) return;
        }
        try (Cursor scope = db.query("SELECT 1 FROM enrollments e JOIN subjects s ON s.subject_id=e.subject_id "
                + "WHERE e.student_id=? AND e.enrollment_status='Enrolled' AND s.instructor_id=? AND (? IS NULL OR e.subject_id=?) LIMIT 1",
                new Object[]{studentId, actor[0], subjectId, subjectId})) {
            if (scope.moveToFirst()) return;
        }
        throw new SecurityException("Sinh viên không thuộc phạm vi phụ trách");
    }

    public static void requireAdminProfileWrite(Context context, androidx.sqlite.db.SupportSQLiteDatabase db, String email) {
        String[] actor = roomActor(context, db);
        if (!"SUPER_ADMIN".equals(actor[1]) && !actor[2].equals(email))
            throw new SecurityException("Chỉ được cập nhật hồ sơ của chính mình");
    }

    public static void requireFaceWrite(Context context, androidx.sqlite.db.SupportSQLiteDatabase db, String id, String type) {
        if ("students".equals(type)) {
            requireStudentWrite(context, db, id, null, false);
        } else {
            try (Cursor owner = db.query("SELECT email FROM admin WHERE admin_id=?", new Object[]{id})) {
                if (!owner.moveToFirst()) throw new IllegalArgumentException("Tài khoản không tồn tại");
                requireAdminProfileWrite(context, db, owner.getString(0));
            }
        }
    }
}
