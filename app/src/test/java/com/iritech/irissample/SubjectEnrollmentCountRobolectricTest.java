package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.view.View;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.iritech.irissample.adapter.SubjectWithSchedulesAdapter;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.model.SubjectWithSchedules;
import java.util.Arrays;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class SubjectEnrollmentCountRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private String teacherId;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin("super@example.invalid", "test-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.insertAdmin("teacher@example.invalid", "test-password", "Teacher", "", "", "", null, "", "TEACHER"));
        teacherId = db.getAdminIdByEmail("teacher@example.invalid");
        assertTrue(db.createSubject("OWN", "Own", null, teacherId, teacherId) > 0);
        assertTrue(db.createSubject("OTHER", "Other", null, teacherId, null) > 0);
        assertTrue(db.createSubject("EMPTY", "Empty", null, teacherId, null) > 0);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','One'),('S2','Two'),('S3','Three')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S1','OWN','Enrolled'),('S2','OWN','Enrolled'),('S3','OTHER','Enrolled')");
    }

    @After public void cleanup() {
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    @Test public void countsArePerCourseIncludingEmptyCourse() {
        assertEquals(2, count("OWN"));
        assertEquals(1, count("OTHER"));
        assertEquals(0, count("EMPTY"));
    }

    @Test public void withdrawnAndSoftDeletedStudentsDoNotCountAsCurrentRoster() {
        assertTrue(db.unenrollStudentFromSubject("S1", "OWN"));
        assertEquals(1, count("OWN"));
        db.getWritableDatabase().execSQL("UPDATE students SET deleted_at=1 WHERE student_id='S2'");
        assertEquals(0, count("OWN"));
        assertEquals(1, count("OTHER"));
    }

    @Test public void instructorProjectionKeepsOnlyAssignedCourseAndItsCount() {
        AccessPolicy.signIn("teacher@example.invalid");
        try (Cursor rows = db.getSubjectsByInstructor(teacherId)) {
            assertEquals(1, rows.getCount());
            assertTrue(rows.moveToFirst());
            assertEquals("OWN", rows.getString(rows.getColumnIndexOrThrow("subject_id")));
            assertEquals(2, rows.getInt(rows.getColumnIndexOrThrow("student_count")));
        }
        try (Cursor rows = db.getSubjectsByInstructor("unassigned-principal")) {
            assertEquals(0, rows.getCount());
        }
    }

    @Test public void recycledCardShowsRealZeroAndHidesUnavailableCount() {
        SubjectWithSchedules populated = new SubjectWithSchedules("OWN", "Own", teacherId);
        populated.setStudentCount(count("OWN"));
        SubjectWithSchedules empty = new SubjectWithSchedules("EMPTY", "Empty", teacherId);
        empty.setStudentCount(count("EMPTY"));
        SubjectWithSchedules unknown = new SubjectWithSchedules("UNKNOWN", "Unknown", teacherId);
        Context themed = new ContextThemeWrapper(context, R.style.AppTheme);
        SubjectWithSchedulesAdapter adapter = new SubjectWithSchedulesAdapter(themed, Arrays.asList(populated, empty, unknown));
        SubjectWithSchedulesAdapter.ViewHolder holder = adapter.onCreateViewHolder(new FrameLayout(themed), 0);
        TextView label = holder.itemView.findViewById(R.id.txtStudentCount);
        adapter.onBindViewHolder(holder, 0);
        assertEquals(context.getString(R.string.subject_student_count, 2), label.getText().toString());
        assertEquals(View.VISIBLE, label.getVisibility());
        adapter.onBindViewHolder(holder, 1);
        assertEquals("Chưa có sinh viên · Thêm SV để điểm danh", label.getText().toString());
        assertEquals(View.VISIBLE, label.getVisibility());
        adapter.onBindViewHolder(holder, 2);
        assertEquals(View.GONE, label.getVisibility());
        adapter.onBindViewHolder(holder, 0);
        assertEquals(View.VISIBLE, label.getVisibility());
    }

    private int count(String subjectId) {
        try (Cursor rows = db.getAllSubjectsWithInstructor()) {
            while (rows.moveToNext()) {
                if (subjectId.equals(rows.getString(rows.getColumnIndexOrThrow("subject_id")))) {
                    return rows.getInt(rows.getColumnIndexOrThrow("student_count"));
                }
            }
        }
        throw new AssertionError("Missing fixture subject " + subjectId);
    }
}
