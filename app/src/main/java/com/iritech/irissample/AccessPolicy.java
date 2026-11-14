package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.widget.Toast;

/** Single source of truth for local application permissions. Unknown identities are denied. */
final class AccessPolicy {
    enum Action {
        PROFILE, ADMIN_MANAGE, SUBJECT_LIST, SUBJECT_VIEW, SUBJECT_CREATE, SUBJECT_EDIT,
        STUDENT_GLOBAL_VIEW, STUDENT_VIEW, STUDENT_EDIT, STUDENT_IMPORT,
        STUDENT_UNENROLL, STUDENT_DELETE_GLOBAL, ATTENDANCE, BACKUP, DEMO, EMAIL_SEND
    }
    enum Decision { DENY, OWN_ONLY, ALLOW }

    private static String signedInEmail;
    private static String signedInRole;
    private static String signedInAdminId;

    private AccessPolicy() { }

    static void signIn(String email) { signIn(email, null, null); }
    static void signIn(String email, String role, String adminId) {
        signedInEmail = email;
        signedInRole = role;
        signedInAdminId = adminId;
    }
    static void signOut() { signedInEmail = signedInRole = signedInAdminId = null; }
    static String email() { return signedInEmail; }

    static Decision decide(String role, Action action, boolean owned) {
        if (action == null || !"SUPER_ADMIN".equals(role) && !"ADMIN".equals(role)) return Decision.DENY;
        if (action == Action.EMAIL_SEND) return Decision.DENY;
        if ("SUPER_ADMIN".equals(role)) return Decision.ALLOW;
        switch (action) {
            case PROFILE:
            case SUBJECT_LIST:
            case SUBJECT_CREATE:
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
        Decision decision = decide(signedInRole != null ? signedInRole : db.getAdminRole(email), action, false);
        if (decision == Decision.ALLOW) return true;
        if (decision != Decision.OWN_ONLY || subjectId == null || subjectId.isEmpty()) return false;
        String adminId = signedInAdminId != null ? signedInAdminId : db.getAdminIdByEmail(email);
        return adminId != null && db.isSubjectOwnedByAdmin(subjectId, adminId);
    }

    static boolean canEditStudent(DatabaseHelper db, String subjectId, String studentId) {
        if (studentId == null || studentId.trim().isEmpty()
                || !can(db, Action.STUDENT_EDIT, subjectId)) return false;
        if ("SUPER_ADMIN".equals(signedInRole != null ? signedInRole : db.getAdminRole(signedInEmail))) return true;
        try (Cursor student = db.getReadableDatabase().rawQuery(
                "SELECT 1 FROM students WHERE student_id = ?", new String[]{studentId})) {
            if (!student.moveToFirst()) return true;
        }
        try (Cursor enrolled = db.getReadableDatabase().rawQuery(
                "SELECT 1 FROM enrollments WHERE student_id = ? AND subject_id = ?",
                new String[]{studentId, subjectId})) {
            return enrolled.moveToFirst();
        }
    }

    static boolean require(Activity activity, DatabaseHelper db, Action action, String subjectId) {
        if (can(db, action, subjectId)) return true;
        Toast.makeText(activity, "Không có quyền truy cập", Toast.LENGTH_SHORT).show();
        activity.finish();
        return false;
    }

    static boolean matchesIntentEmail(Intent intent) {
        String supplied = intent.getStringExtra("USER_EMAIL");
        return signedInEmail != null && signedInEmail.equals(supplied);
    }
}
