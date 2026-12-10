package com.iritech.irissample;

import java.time.Instant;
import org.junit.Test;
import static org.junit.Assert.*;

public class AssistantDepthTest {
    private final AssistantIntentModel model=new AssistantIntentModel();
    @Test public void extractsNewDestinationsAndBothEntityOrders(){
        AssistantPlan p=model.interpret("Xem chuyên cần môn Android tuần này",false);
        assertEquals("INSIGHTS",p.action);assertEquals("android",p.query);assertEquals("WEEK",p.time);
        p=model.interpret("Xem điểm chuyên cần sinh viên Nguyễn Văn An môn Android hôm nay",false);
        assertEquals("nguyen van an",p.studentQuery);assertEquals("android",p.query);assertEquals("TODAY",p.time);
        p=model.interpret("Xuất PDF môn Android sinh viên SV001 tháng này",false);
        assertEquals("PDF",p.action);assertEquals("sv001",p.studentQuery);assertEquals("MONTH",p.time);
        assertEquals("SCHEDULE",model.interpret("Mở lịch học",false).action);
        assertEquals("REPORT",model.interpret("Xem lịch sử điểm danh môn Android tuần này",false).action);
    }
    @Test public void rejectsUnsupportedPeriodsWritesAndStudentStaffRoutes(){
        for(String text:new String[]{"Xem chuyên cần hôm qua","Mở lịch học tuần này","Xóa chuyên cần môn Android","Xem chuyên cần môn Android và xóa sinh viên"})
            assertEquals(text,"CLARIFY",model.interpret(text,false).action);
        assertEquals("CLARIFY",model.interpret("Xuất PDF môn Android",true).action);
        assertEquals("CLARIFY",model.interpret("Xem chuyên cần môn Android tuần này",true).action);
    }
    @Test public void relativeDatesUseVietnamCalendarAndMondayWeekAcrossYears(){
        long now=Instant.parse("2026-12-31T18:00:00Z").toEpochMilli();
        AssistantTimeRange today=AssistantTimeRange.resolve("TODAY",now);
        assertEquals("2027-01-01",today.from);assertEquals(today.from,today.to);
        AssistantTimeRange week=AssistantTimeRange.resolve("WEEK",now);
        assertEquals("2026-12-28",week.from);assertEquals("2027-01-03",week.to);
        AssistantTimeRange month=AssistantTimeRange.resolve("MONTH",Instant.parse("2024-02-15T00:00:00Z").toEpochMilli());
        assertEquals("2024-02-01",month.from);assertEquals("2024-02-29",month.to);
        assertThrows(IllegalArgumentException.class,()->AssistantTimeRange.resolve("YESTERDAY",now));
    }
    @Test public void scoresOnlyRecordedOutcomesAndNoDataIsNotZero(){
        AttendanceGradePolicy p=AttendanceGradePolicy.defaults();
        assertEquals(8.125,p.score(2,1,1,0),.00001);
        assertEquals(0,p.score(0,0,0,2),.00001);
        assertNull(p.score(0,0,0,0));
        assertEquals(10,new AttendanceGradePolicy(1,1,1,1).score(0,0,0,3),.00001);
        assertThrows(IllegalArgumentException.class,()->new AttendanceGradePolicy(1,Double.NaN,.5,0));
        assertThrows(IllegalArgumentException.class,()->new AttendanceGradePolicy(1,2,.5,0));
        assertThrows(IllegalArgumentException.class,()->p.score(-1,0,0,0));
    }
    @Test public void snapshotAndCsvKeepLateWeightsAndUnknownsDistinct(){
        AttendancePdfSnapshot.Row row=new AttendancePdfSnapshot.Row("=SUM(1)","Synthetic",6,2,1,0,1,2);
        AttendancePdfSnapshot data=new AttendancePdfSnapshot("12345678-1234-1234-1234-123456789abc","DEMO","Synthetic","","",null,null,"fixture",
                AttendancePdfSnapshot.Source.SERVER_SESSIONS,1,20,java.util.Collections.singletonList(row));
        assertEquals(8.125,row.grade(data.gradePolicy),.00001);
        String csv=new String(AttendanceGradeCsv.render(data),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("advisory_score_10"));assertTrue(csv.contains("\"8.13\""));assertTrue(csv.contains("\"'=SUM(1)\""));
        assertTrue(csv.contains("UNRECORDED excluded"));
        assertNull(new AttendancePdfSnapshot.Row("A","",4,3,0,0,1).grade(data.gradePolicy));
        AttendancePdfSnapshot other=new AttendancePdfSnapshot(data.id,data.subject,data.subjectName,data.school,data.period,data.from,data.to,data.actor,data.source,data.created,data.threshold,data.rows,new AttendanceGradePolicy(1,1,.5,0));
        assertNotEquals(data.dataDigest(),other.dataDigest());
    }
}
