package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import org.robolectric.shadows.ShadowDialog;
import com.github.mikephil.charting.charts.PieChart;
import com.iritech.irissample.model.AttendanceRecord;
import java.util.List;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class AttendanceDailyCsvRobolectricTest {
    private Context context;
    private DatabaseHelper db;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        subject("CSV_DAY");
        subject("CSV_OTHER");
        for (String id : new String[]{"ISO", "LEGACY", "ABSENT"}) {
            ContentValues student = new ContentValues();
            student.put(DatabaseHelper.COL_STUDENT_ID, id);
            student.put(DatabaseHelper.COL_FULL_NAME, "QA " + id);
            student.put(DatabaseHelper.COL_EMAIL, id + "@example.invalid");
            db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_STUDENTS, null, student);
            ContentValues enrollment = new ContentValues();
            enrollment.put(DatabaseHelper.COL_SUBJECT_ID, "CSV_DAY");
            enrollment.put(DatabaseHelper.COL_STUDENT_ID, id);
            enrollment.put(DatabaseHelper.COL_ENROLLMENT_STATUS, "Enrolled");
            db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_ENROLLMENTS, null, enrollment);
        }
        history("ISO", "CSV_DAY", "2026-12-03", "08:00:00");
        history("LEGACY", "CSV_DAY", "03/12/2026", "08:16:00");
        history("ABSENT", "CSV_OTHER", "2026-12-03", "07:59:00");
        history("ABSENT", "CSV_DAY", "2026-12-02", "07:58:00");
        history("ABSENT", "CSV_DAY", "04/12/2026", "07:57:00");
    }

    @After public void tearDown() {
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    @Test public void legacySelectionExportsBothFormatsAndExactCourseDay() throws Exception {
        assertDailyCsv("03/12/2026");
    }

    @Test public void isoSelectionExportsBothFormatsAndExactCourseDay() throws Exception {
        assertDailyCsv("2026-12-03");
    }

    @Test public void dailyCsvEscapesSpreadsheetCellsAndMultilineMetadata() throws Exception {
        assertSafeSpreadsheetExport("writeDayModeCsv");
    }

    @Test public void semesterCsvEscapesSpreadsheetCellsAndMultilineMetadata() throws Exception {
        assertSafeSpreadsheetExport("writeSemesterModeCsv");
    }

    private void assertSafeSpreadsheetExport(String writer) throws Exception {
        ContentValues malicious = new ContentValues();
        malicious.put(DatabaseHelper.COL_FULL_NAME, "=1+1");
        malicious.put(DatabaseHelper.COL_EMAIL, "+SUM(1;2)");
        db.getWritableDatabase().update(DatabaseHelper.TABLE_STUDENTS, malicious,
                DatabaseHelper.COL_STUDENT_ID + "=?", new String[]{"ISO"});
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "CSV_DAY");
        set(activity, "singleDaySelectedDate", "2026-12-03");
        set(activity, "currentSubjectName", "Môn; tiếng Việt\r\n=1+1");
        set(activity, "currentInstructorName", "QA \"Teacher\"");
        set(activity, "subjectTimeSlotStr", "Thứ 5 - 08:00 đến 10:00");
        File file = File.createTempFile("safe-report-", ".csv", context.getCacheDir());
        try {
            Method write = AttendanceManagementActivity.class.getDeclaredMethod(writer, java.io.OutputStream.class);
            write.setAccessible(true);
            try (FileOutputStream output = new FileOutputStream(file)) { write.invoke(activity, output); }
            String csv = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertTrue(csv.startsWith("\uFEFF"));
            assertTrue(csv, csv.contains("ISO;'=1+1;\"'+SUM(1;2)\""));
            assertFalse(csv, csv.contains("ISO;=1+1;"));
            assertTrue(csv, csv.contains("\"Tên môn học: Môn; tiếng Việt\r\n=1+1\"\r\n"));
            assertTrue(csv, csv.contains("\"Giảng viên phụ trách: QA \"\"Teacher\"\"\"\r\n"));
        } finally { Files.deleteIfExists(file.toPath()); }
    }

    @Test public void legacySemesterBoundsIncludeIsoHistory() throws Exception {
        assertSemesterCsv("03/12/2026", "03/12/2026");
    }

    @Test public void isoSemesterBoundsIncludeLegacyHistory() throws Exception {
        assertSemesterCsv("2026-12-03", "2026-12-03");
    }

    @Test public void semesterAggregateCountsMixedDateFormatsAsOneSession() throws Exception {
        assertSemesterAggregate("2026-12-03");
    }

    @Test public void semesterAggregateLegacyBoundsKeepSameAttendanceFractions() throws Exception {
        assertSemesterAggregate("03/12/2026");
    }

    private void assertSemesterAggregate(String date) throws Exception {
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "CSV_DAY");
        set(activity, "filterStartDate", date);
        set(activity, "filterEndDate", date);
        set(activity, "subjectTimeSlotStr", "Thứ 5 - 08:00 đến 10:00");
        Method load = AttendanceManagementActivity.class.getDeclaredMethod("loadSemesterAggregateRecords");
        load.setAccessible(true);
        load.invoke(activity);
        Field recordsField = AttendanceManagementActivity.class.getDeclaredField("fullRecordList");
        recordsField.setAccessible(true);
        List<AttendanceRecord> records = (List<AttendanceRecord>) recordsField.get(activity);
        assertEquals(3, records.size());
        for (AttendanceRecord record : records) {
            assertEquals(record.getStudentId(), 1, record.getTotalSessionCount());
            assertEquals(record.getStudentId(), "ISO".equals(record.getStudentId()) ? 1 : 0,
                    record.getOnTimeSessionCount());
            assertEquals(record.getStudentId(), "LEGACY".equals(record.getStudentId()) ? 1 : 0,
                    record.getLateSessionCount());
            assertEquals(record.getStudentId(), "ABSENT".equals(record.getStudentId()) ? 1 : 0,
                    record.getAbsentSessionCount());
        }
    }

    @Test public void semesterChartMatchesMixedDateAttendanceFractions() throws Exception {
        assertChart("2026-12-03", true);
    }

    @Test public void dayChartMatchesMixedDateAttendanceCounts() throws Exception {
        assertChart("03/12/2026", false);
    }

    private void assertChart(String date, boolean semester) throws Exception {
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "CSV_DAY");
        set(activity, "filterStartDate", date);
        set(activity, "filterEndDate", date);
        set(activity, "isSemesterMode", semester);
        set(activity, "subjectTimeSlotStr", "Thứ 5 - 08:00 đến 10:00");
        PieChart chart = new PieChart(context);
        set(activity, "pieChartAttendance", chart);
        TextView[] rows = new TextView[4];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = new TextView(context);
            set(activity, "txtStatRow" + (i + 1), rows[i]);
        }
        Method calculate = AttendanceManagementActivity.class.getDeclaredMethod("calculateAndShowChart");
        calculate.setAccessible(true);
        calculate.invoke(activity);
        assertEquals(3, chart.getData().getDataSetByIndex(0).getEntryCount());
        for (int i = 0; i < 3; i++) {
            assertEquals("chart status " + i, 1f,
                    chart.getData().getDataSetByIndex(0).getEntryForIndex(i).getValue(), 0f);
            assertTrue(rows[i + 1].getText().toString(), rows[i + 1].getText().toString()
                    .endsWith(semester ? "33%" : "1 SV"));
        }
    }

    @Test public void studentDialogCountsMixedFormatsAsOneSemesterDay() throws Exception {
        assertStudentDialog("ISO", "2026-12-03", 1, 0, 0);
        assertStudentDialog("LEGACY", "03/12/2026", 0, 1, 0);
        assertStudentDialog("ABSENT", "2026-12-03", 0, 0, 1);
    }

    @Test public void studentDialogDoesNotDoubleCountSameStatusAcrossDateFormats() throws Exception {
        history("ISO", "CSV_DAY", "03/12/2026", "08:01:00");
        history("LEGACY", "CSV_DAY", "2026-12-03", "08:17:00");
        assertStudentDialog("ISO", "03/12/2026", 1, 0, 0);
        assertStudentDialog("LEGACY", "2026-12-03", 0, 1, 0);
    }

    private void assertStudentDialog(String student, String date, int onTime, int late, int absent) throws Exception {
        ContentValues range = new ContentValues();
        range.put(DatabaseHelper.COL_SUBJECT_SEMESTER_START, date);
        range.put(DatabaseHelper.COL_SUBJECT_SEMESTER_END, date);
        db.getWritableDatabase().update(DatabaseHelper.TABLE_SUBJECTS, range,
                DatabaseHelper.COL_SUBJECT_ID + "=?", new String[]{"CSV_DAY"});
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        activity.setTheme(R.style.AppTheme);
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "CSV_DAY");
        set(activity, "subjectTimeSlotStr", "Thứ 5 - 08:00 đến 10:00");
        Method show = AttendanceManagementActivity.class.getDeclaredMethod("showStudentStatsDialog", AttendanceRecord.class);
        show.setAccessible(true);
        show.invoke(activity, new AttendanceRecord(student, "QA " + student));
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        try {
            assertEquals("Tổng số buổi học: 1", ((TextView) dialog.findViewById(R.id.dialogTotalSessions)).getText().toString());
            assertEquals(onTime + " buổi", ((TextView) dialog.findViewById(R.id.dialogOnTimeCount)).getText().toString());
            assertEquals(late + " buổi", ((TextView) dialog.findViewById(R.id.dialogLateCount)).getText().toString());
            assertEquals(absent + " buổi", ((TextView) dialog.findViewById(R.id.dialogAbsentCount)).getText().toString());
        } finally {
            dialog.dismiss();
        }
    }

    private void assertSemesterCsv(String start, String end) throws Exception {
        ContentValues range = new ContentValues();
        range.put(DatabaseHelper.COL_SUBJECT_SEMESTER_START, start);
        range.put(DatabaseHelper.COL_SUBJECT_SEMESTER_END, end);
        db.getWritableDatabase().update(DatabaseHelper.TABLE_SUBJECTS, range,
                DatabaseHelper.COL_SUBJECT_ID + "=?", new String[]{"CSV_DAY"});
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "CSV_DAY");
        set(activity, "subjectTimeSlotStr", "Thứ 5 - 08:00 đến 10:00");
        File file = File.createTempFile("semester-csv-", ".csv", context.getCacheDir());
        try {
            Method write = AttendanceManagementActivity.class.getDeclaredMethod("writeSemesterModeCsv", java.io.OutputStream.class);
            write.setAccessible(true);
            try (FileOutputStream output = new FileOutputStream(file)) {
                write.invoke(activity, output);
            }
            String csv = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertTrue(csv, csv.contains("Mã Sinh Viên;Họ Tên;Email;03/12/2026\r\n")
                    || csv.contains("Mã Sinh Viên;Họ Tên;Email;03/12/2026\n"));
            csv.lines().filter(line -> line.contains("@example.invalid"))
                    .forEach(line -> assertEquals(line, 4, line.split(";", -1).length));
            assertTrue(csv, csv.contains("ISO;QA ISO;ISO@example.invalid;08:00:00 - Đúng giờ"));
            assertTrue(csv, csv.contains("LEGACY;QA LEGACY;LEGACY@example.invalid;08:16:00 - Đi muộn"));
            assertTrue(csv, csv.contains("ABSENT;QA ABSENT;ABSENT@example.invalid;Vắng mặt"));
            assertTrue(csv, csv.contains("08:00:00 - Đúng giờ"));
            assertTrue(csv, csv.contains("08:16:00 - Đi muộn"));
            assertFalse(csv, csv.contains("07:59:00"));
            assertFalse(csv, csv.contains("07:58:00"));
            assertFalse(csv, csv.contains("07:57:00"));
            assertEquals(csv, 3, csv.lines().filter(line -> line.contains("@example.invalid")).count());
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private void assertDailyCsv(String date) throws Exception {
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "CSV_DAY");
        set(activity, "singleDaySelectedDate", date);
        set(activity, "subjectTimeSlotStr", "Thứ 5 - 08:00 đến 10:00");
        File file = File.createTempFile("daily-csv-", ".csv", context.getCacheDir());
        try {
            Method write = AttendanceManagementActivity.class.getDeclaredMethod("writeDayModeCsv", java.io.OutputStream.class);
            write.setAccessible(true);
            try (FileOutputStream output = new FileOutputStream(file)) {
                write.invoke(activity, output);
            }
            String csv = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertTrue(csv.startsWith("\uFEFF"));
            assertTrue(csv, csv.contains("ISO;QA ISO;ISO@example.invalid;Đúng giờ;08:00:00"));
            assertTrue(csv, csv.contains("LEGACY;QA LEGACY;LEGACY@example.invalid;Đi muộn;08:16:00"));
            assertTrue(csv, csv.contains("ABSENT;QA ABSENT;ABSENT@example.invalid;Vắng mặt;-"));
            assertFalse(csv, csv.contains("07:59:00"));
            assertFalse(csv, csv.contains("07:58:00"));
            assertFalse(csv, csv.contains("07:57:00"));
            assertEquals(csv, 3, csv.lines().filter(line -> line.contains("@example.invalid")).count());
        } finally {
            Files.deleteIfExists(file.toPath());
        }
    }

    private void subject(String id) {
        ContentValues row = new ContentValues();
        row.put(DatabaseHelper.COL_SUBJECT_ID, id);
        row.put(DatabaseHelper.COL_SUBJECT_NAME, "QA " + id);
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_SUBJECTS, null, row);
    }

    private void history(String student, String subject, String date, String time) {
        ContentValues row = new ContentValues();
        row.put(DatabaseHelper.COL_STUDENT_ID, student);
        row.put(DatabaseHelper.COL_SUBJECT_ID, subject);
        row.put(DatabaseHelper.COL_CHECKIN_DATE, date);
        row.put(DatabaseHelper.COL_CHECKIN_TIME, time);
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_CHECKIN_HISTORY, null, row);
    }

    private void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test public void twoShiftsUseSeparateRowsAndIgnoreWithdrawnOrExcusedScans() throws Exception {
        db.getWritableDatabase().execSQL("INSERT INTO local_class_sessions VALUES('CSV_DAY','20261203 13:00',1,'QA')");
        db.getWritableDatabase().execSQL("UPDATE enrollments SET enrollment_status='Not Enrolled' WHERE student_id='LEGACY'");
        db.getWritableDatabase().execSQL("INSERT INTO local_attendance_excused VALUES('CSV_DAY','ABSENT','20261203 13:00','QA',1,'QA')");
        history("ISO", "CSV_DAY", "03/12/2026", "13:15:01");
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "CSV_DAY");
        set(activity, "singleDaySelectedDate", "03/12/2026");
        set(activity, "subjectTimeSlotStr", "Thứ 5 - 08:00 đến 10:00");
        Method write = AttendanceManagementActivity.class.getDeclaredMethod("writeDayModeCsv", java.io.OutputStream.class);
        write.setAccessible(true);
        java.io.ByteArrayOutputStream stream = new java.io.ByteArrayOutputStream();
        write.invoke(activity, stream);
        String csv = stream.toString("UTF-8");
        assertFalse(csv.contains("LEGACY;"));
        assertEquals(4, csv.lines().filter(line -> line.contains("@example.invalid")).count());
        assertTrue(csv, csv.contains("Đi muộn;13:15:01;13:00"));
        assertTrue(csv, csv.contains("Vắng có phép;-;13:00"));
        assertTrue(csv, csv.contains("Đúng giờ;08:00:00;Ca đầu"));
    }
}
