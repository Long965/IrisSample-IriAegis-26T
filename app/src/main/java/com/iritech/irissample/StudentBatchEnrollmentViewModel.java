package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One course load and atomic membership save, retained through dialog recreation. */
public final class StudentBatchEnrollmentViewModel extends ViewModel {
    static final class Course {
        final String id, label;
        Course(String id, String name) { this.id = id; label = name + " (" + id + ")"; }
    }
    static final class State {
        final List<Course> courses;
        final boolean loading, saving, saved, failed;
        State(List<Course> courses, boolean loading, boolean saving, boolean saved, boolean failed) {
            this.courses = courses; this.loading = loading; this.saving = saving;
            this.saved = saved; this.failed = failed;
        }
    }
    final MutableLiveData<State> state = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Context context;
    private Bundle identity;
    private List<String> students;
    private volatile boolean closed;

    void initialize(Context input, Bundle captured, List<String> selected) {
        if (context != null) return;
        context = input.getApplicationContext(); identity = new Bundle(captured);
        students = new ArrayList<>(new java.util.LinkedHashSet<>(selected));
        state.setValue(new State(Collections.emptyList(), true, false, false, false));
        worker.execute(() -> {
            try { publish(new State(loadCourses(), false, false, false, false)); }
            catch (Exception error) { publish(new State(Collections.emptyList(), false, false, false, true)); }
        });
    }

    boolean authorized() {
        return context != null && new ExistingStudentEnrollmentRepository(context, null, identity).sameIdentity()
                && AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.STUDENT_GLOBAL_VIEW, null);
    }

    private List<Course> loadCourses() {
        synchronized (DatabaseWriteLock.class) {
            if (!authorized()) throw new SecurityException();
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            boolean all = "SUPER_ADMIN".equals(helper.getAdminRole(AccessPolicy.email()));
            List<Course> courses = new ArrayList<>();
            try (Cursor rows = helper.getReadableDatabase().rawQuery(
                    "SELECT subject_id,subject_name FROM subjects"
                            + (all ? "" : " WHERE instructor_id=?") + " ORDER BY subject_name,subject_id",
                    all ? null : new String[]{helper.getAdminIdByEmail(AccessPolicy.email())})) {
                while (rows.moveToNext()) courses.add(new Course(rows.getString(0), rows.getString(1)));
            }
            if (!authorized()) throw new SecurityException();
            return courses;
        }
    }

    ScheduleConflictGuard.Conflict businessError;
    void save(String subject) {
        State current = state.getValue();
        if (closed || current == null || current.loading || current.saving || current.saved
                || current.failed || students.isEmpty()) return;
        boolean offered = false;
        for (Course course : current.courses) if (course.id.equals(subject)) offered = true;
        if (!offered) return;
        businessError = null;
        state.setValue(new State(current.courses, false, true, false, false));
        worker.execute(() -> {
            try {
                if (!authorized()) throw new SecurityException();
                new ExistingStudentEnrollmentRepository(context, subject, identity).save(students);
                publish(new State(Collections.emptyList(), false, false, true, false));
            } catch (ScheduleConflictGuard.Conflict conflict) {
                businessError = conflict;
                publish(new State(current.courses, false, false, false, false));
            } catch (Exception error) {
                publish(new State(Collections.emptyList(), false, false, false, true));
            }
        });
    }

    private void publish(State next) {
        main.post(() -> {
            if (!closed) state.setValue(authorized() ? next
                    : new State(Collections.emptyList(), false, false, false, true));
        });
    }

    @Override protected void onCleared() {
        closed = true; worker.shutdown(); main.removeCallbacksAndMessages(null);
    }
}
