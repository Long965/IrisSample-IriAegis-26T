package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class CsvHeaderTest {
    @Test public void eachImportRejectsTheOtherEntityIds() {
        assertTrue(AdminListActivity.isTeacherCsvHeader("email,full_name,password,phone,admin_code"));
        assertFalse(AdminListActivity.isTeacherCsvHeader("student_id,full_name,phone,email"));
        assertTrue(SubjectListActivity.isSubjectCsvHeader("subject_id,subject_name,time_slot,instructor_id"));
        assertFalse(SubjectListActivity.isSubjectCsvHeader("admin_id,email,full_name"));
    }
}
