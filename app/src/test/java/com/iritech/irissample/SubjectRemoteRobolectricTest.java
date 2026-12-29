package com.iritech.irissample;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class SubjectRemoteRobolectricTest {
    @Test public void deleteOnlyAddressesEnrollmentAndHasNoBody() {
        okhttp3.Request request = SubjectRemote.subjectRequest("https://example.invalid/", "03", "a/b", 0);
        assertEquals("DELETE", request.method());
        assertEquals("/api/v1/subjects/03/students/a%2Fb", request.url().encodedPath());
        assertNull(request.body());
    }

    @Test public void countsAcceptListAliasesAndDetailWithoutInventingMissingCounts() throws Exception {
        JSONObject row = new JSONObject().put("subject_id", "03").put("student_count", 0);
        JSONArray rows = new JSONArray().put(row).put(new JSONObject().put("subject_id", "04"));
        for (String key : new String[]{"items", "subjects"}) {
            JSONObject page = new JSONObject().put(key, rows).put("offset", 0).put("total", 3);
            assertEquals(Integer.valueOf(0), SubjectRemote.parseCounts(page).get("03"));
            assertFalse(SubjectRemote.parseCounts(page).containsKey("04"));
            assertEquals(2, SubjectRemote.nextOffset(page, 0));
            assertEquals(-1, SubjectRemote.nextOffset(page, 2));
        }
        assertEquals(Integer.valueOf(0), SubjectRemote.parseCounts(new JSONObject().put("subject", row)).get("03"));
    }

    @Test public void optionalSummaryFiltersUseIsoDates() {
        assertEquals("attendance-summary", SubjectRemote.summaryPath(null, null));
        assertEquals("attendance-summary?date_from=2026-12-01&date_to=2026-12-30",
                SubjectRemote.summaryPath("01/12/2026", "2026-12-30"));
    }
    @Test public void impossibleSummaryDateIsRejectedBeforeBuildingQuery() {
        for (String date : new String[]{"31/02/2026", "2027-02-29", "2026-13-01", ""}) {
            try {
                SubjectRemote.summaryPath(date, null);
                fail("Invalid calendar date accepted: " + date);
            } catch (IllegalArgumentException expected) { /* no guessed calendar day */ }
        }
    }

    @Test public void currentPresenceDoesNotForceEndedSessionOrAbsence() throws Exception {
        JSONObject row = new JSONObject().put("student_id", "a").put("present_count", 1)
                .put("absent_count", 0).put("attendance_rate", 1.0);
        JSONObject second = new JSONObject().put("student_id", "b").put("present_count", 0)
                .put("absent_count", 0).put("attendance_rate", JSONObject.NULL);
        JSONObject data = new JSONObject().put("subject_id", "03").put("total_sessions", 0)
                .put("items", new JSONArray().put(row).put(second));
        SubjectRemote.Summary summary = new SubjectRemote.Summary("03", data);
        assertEquals(0, summary.sessions);
        assertEquals(1, summary.present);
        assertEquals(0, summary.absent);
        assertTrue(summary.students.get("b").contains("Chưa có kết quả"));
        try {
            new SubjectRemote.Summary("04", data);
            fail("Wrong subject accepted");
        } catch (JSONException expected) { /* reject mismatched response */ }
    }
}
