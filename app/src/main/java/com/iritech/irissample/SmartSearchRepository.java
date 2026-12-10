package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;

/** Only public identifiers/names in the current staff scope; no credentials or face data. */
final class SmartSearchRepository {
    private final Context context;
    private final Bundle identity;
    private final String role;

    SmartSearchRepository(Context context, Bundle identity, String role) {
        this.context = context.getApplicationContext();
        this.identity = new Bundle(identity);
        this.role = role;
    }

    boolean current() {
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        return new ExistingStudentEnrollmentRepository(context, null, identity).sameIdentity()
                && role != null && role.equals(db.getAdminRole(AccessPolicy.email()))
                && AccessPolicy.can(db, AccessPolicy.Action.SUBJECT_LIST, null);
    }

    List<SmartSearchEngine.Entry> load() {
        synchronized (DatabaseWriteLock.class) {
            requireCurrent();
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            String admin = helper.getAdminIdByEmail(AccessPolicy.email());
            boolean all = "SUPER_ADMIN".equals(role);
            List<SmartSearchEngine.Entry> entries = new ArrayList<>();
            String condition = all ? "" : " WHERE instructor_id=?";
            try (Cursor rows = helper.getReadableDatabase().rawQuery(
                    "SELECT subject_id,subject_name FROM subjects" + condition + " ORDER BY subject_id",
                    all ? null : new String[]{admin})) {
                while (rows.moveToNext()) entries.add(new SmartSearchEngine.Entry(
                        SmartSearchEngine.Kind.COURSE, rows.getString(0), rows.getString(1),
                        context.getString(R.string.search_course_detail, rows.getString(0)), ""));
            }
            String studentScope = all ? "" : " AND EXISTS (SELECT 1 FROM enrollments e JOIN subjects s "
                    + "ON s.subject_id=e.subject_id WHERE e.student_id=st.student_id AND s.instructor_id=?)";
            try (Cursor rows = helper.getReadableDatabase().rawQuery(
                    "SELECT st.student_id,st.full_name FROM students st WHERE st.deleted_at IS NULL"
                            + studentScope + " ORDER BY st.student_id", all ? null : new String[]{admin})) {
                while (rows.moveToNext()) entries.add(new SmartSearchEngine.Entry(
                        SmartSearchEngine.Kind.STUDENT, rows.getString(0), rows.getString(1),
                        context.getString(R.string.search_student_detail, rows.getString(0)), ""));
            }
            requireCurrent();
            return entries;
        }
    }

    boolean visible(SmartSearchEngine.Entry entry) {
        if (!current()) return false;
        if (entry.kind == SmartSearchEngine.Kind.FUNCTION) return true;
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (entry.kind == SmartSearchEngine.Kind.COURSE) {
            try (Cursor row = helper.getReadableDatabase().rawQuery(
                    "SELECT 1 FROM subjects WHERE subject_id=?", new String[]{entry.id})) {
                return row.moveToFirst() && AccessPolicy.can(helper, AccessPolicy.Action.SUBJECT_VIEW, entry.id);
            }
        }
        try (Cursor row = helper.getReadableDatabase().rawQuery(
                "SELECT 1 FROM students st WHERE st.student_id=? AND st.deleted_at IS NULL AND "
                        + "(?='SUPER_ADMIN' OR EXISTS (SELECT 1 FROM enrollments e JOIN subjects s "
                        + "ON s.subject_id=e.subject_id WHERE e.student_id=st.student_id AND s.instructor_id=?))",
                new String[]{entry.id, role, helper.getAdminIdByEmail(AccessPolicy.email())})) {
            return row.moveToFirst();
        }
    }

    boolean enrolled(String course,String student){
        requireCurrent();
        DatabaseHelper helper=DatabaseHelper.getInstance(context);
        if(!AccessPolicy.can(helper,AccessPolicy.Action.ATTENDANCE,course))return false;
        try(Cursor row=helper.getReadableDatabase().rawQuery("SELECT 1 FROM enrollments e JOIN students s ON s.student_id=e.student_id WHERE e.subject_id=? AND e.student_id=? AND s.deleted_at IS NULL",new String[]{course,student})){
            return row.moveToFirst()&&current();
        }
    }

    private void requireCurrent() { if (!current()) throw new SecurityException("Search session changed"); }
}
