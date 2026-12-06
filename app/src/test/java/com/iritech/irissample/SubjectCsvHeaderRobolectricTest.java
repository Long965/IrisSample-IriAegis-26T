package com.iritech.irissample;



import android.database.Cursor;




import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SubjectCsvHeaderRobolectricTest {
    private static final String ADMIN_EMAIL = "subject_csv_qa@example.invalid";

    @Before public void setUp() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(RuntimeEnvironment.getApplication())
                .insertSuperAdmin(ADMIN_EMAIL, "test-only-password", "QA Admin", "", "", "", null, ""));
    }

    @After public void tearDown() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void acceptsSubjectSamplesWithOptionalInstructor() {
        assertTrue(SubjectListActivity.isSubjectCsvHeader("subject_id,subject_name,time_slot"));
        assertTrue(SubjectListActivity.isSubjectCsvHeader("\uFEFFsubject_id,subject_name,time_slot,instructor_id"));
    }

    @Test public void rejectsAdminAndStudentSamples() {
        assertFalse(SubjectListActivity.isSubjectCsvHeader("email,full_name,password,phone,admin_code"));
        assertFalse(SubjectListActivity.isSubjectCsvHeader("student_id,full_name,phone,email,photo_path"));
        assertFalse(SubjectListActivity.isSubjectCsvHeader("subject_id,subject_name"));
    }

    @Test public void wrongSamplesAreRejectedBeforeCreatingSubjects() throws Exception {
        for (String header : new String[]{"email,full_name,password,phone,admin_code", "student_id,full_name,phone,email,photo_path"}) {
            try {
                SubjectCsvParser.parse(new java.io.BufferedReader(new java.io.StringReader(header + "\n")));
                org.junit.Assert.fail("Wrong CSV header accepted");
            } catch (IllegalArgumentException expected) {
                assertEquals(SubjectCsvParser.INVALID_HEADER, expected.getMessage());
            }
        }
        try (Cursor rows = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication())
                .getReadableDatabase().rawQuery("SELECT COUNT(*) FROM subjects", null)) {
            assertTrue(rows.moveToFirst()); assertEquals(0, rows.getInt(0));
        }
    }
}