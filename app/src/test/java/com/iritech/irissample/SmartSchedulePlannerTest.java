package com.iritech.irissample;

import org.junit.Test;
import java.text.SimpleDateFormat;
import java.util.*;
import static org.junit.Assert.*;

public class SmartSchedulePlannerTest {
    static long time(String value){try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.ROOT);f.setTimeZone(SmartSchedulePlanner.ZONE);return f.parse(value).getTime();}catch(Exception e){throw new AssertionError(e);}}
    private SmartSchedulePlanner.Course course(String slot,String from,String to){return new SmartSchedulePlanner.Course("C","Course",slot,from,to);}
    private List<SmartSchedulePlanner.Occurrence> rows(String slot,String now){return SmartSchedulePlanner.upcoming(Collections.singletonList(course(slot,null,null)),time(now),8);}
    @Test public void allWeekdaysAreRecognized(){List<SmartSchedulePlanner.Occurrence> r=rows("Thứ 2, Thứ 4 - 7:00 đến 9:00","2026-12-07 07:30");assertEquals(3,r.size());assertTrue(r.get(0).ongoing(time("2026-12-07 07:30")));assertEquals(time("2026-12-09 07:00"),r.get(1).start);}
    @Test public void noCurrentClassAtEndBoundary(){List<SmartSchedulePlanner.Occurrence> r=rows("Thứ 2 - 7:00 đến 9:00","2026-12-07 09:00");assertFalse(r.get(0).ongoing(time("2026-12-07 09:00")));assertEquals(time("2026-12-14 07:00"),r.get(0).start);}
    @Test public void startBoundaryIncluded(){assertTrue(rows("Thứ 2 - 7:00 đến 9:00","2026-12-07 07:00").get(0).ongoing(time("2026-12-07 07:00")));}
    @Test public void overnightUsesPreviousScheduledDay(){List<SmartSchedulePlanner.Occurrence> r=rows("Chủ nhật - 22:00 đến 2:00","2026-12-07 01:00");assertEquals(time("2026-12-06 22:00"),r.get(0).start);assertEquals(time("2026-12-07 02:00"),r.get(0).end);assertTrue(r.get(0).ongoing(time("2026-12-07 01:00")));}
    @Test public void invalidAndMissingSlotsNeverBecomeDaily(){for(String s:new String[]{null,"","Thứ 2 - 25:00 đến 26:00","Thứ 2 - 12:00 đến 7:00","Monday 7-9"})assertTrue(rows(s,"2026-12-07 07:00").isEmpty());}
    @Test public void semesterBoundsAreInclusiveAndAcceptBothDateFormats(){List<SmartSchedulePlanner.Occurrence> r=SmartSchedulePlanner.upcoming(Collections.singletonList(course("Thứ 2, Thứ 4 - 7:00 đến 9:00","07/12/2026","2026-12-09")),time("2026-12-07 06:00"),8);assertEquals(2,r.size());}
    @Test public void malformedOrReversedSemesterIsOmitted(){for(String[] bounds:new String[][]{{"31/02/2026",null},{"10/12/2026","07/12/2026"},{"2026-12-07junk",null}})assertTrue(SmartSchedulePlanner.upcoming(Collections.singletonList(course("Thứ 2 - 7:00 đến 9:00",bounds[0],bounds[1])),time("2026-12-07 06:00"),8).isEmpty());}
    @Test public void overnightOnLastSemesterDayStillFinishes(){List<SmartSchedulePlanner.Occurrence> r=SmartSchedulePlanner.upcoming(Collections.singletonList(course("Chủ nhật - 22:00 đến 2:00","06/12/2026","06/12/2026")),time("2026-12-07 01:00"),1);assertEquals(1,r.size());}
    @Test public void phoneTimezoneDoesNotChangeBusinessTimezone(){TimeZone previous=TimeZone.getDefault();try{TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));assertTrue(rows("Thứ 2 - 7:00 đến 9:00","2026-12-07 07:30").get(0).ongoing(time("2026-12-07 07:30")));}finally{TimeZone.setDefault(previous);}}
    @Test public void overlappingCoursesHaveStableOrdering(){List<SmartSchedulePlanner.Course> courses=Arrays.asList(new SmartSchedulePlanner.Course("B","B","Thứ 2 - 7:00 đến 9:00",null,null),course("Thứ 2 - 7:00 đến 9:00",null,null));List<SmartSchedulePlanner.Occurrence> r=SmartSchedulePlanner.upcoming(courses,time("2026-12-07 07:30"),1);assertEquals(2,r.size());assertEquals("B",r.get(0).course.id);assertTrue(r.get(1).ongoing(time("2026-12-07 07:30")));}
    @Test(expected=IllegalArgumentException.class) public void horizonIsBounded(){SmartSchedulePlanner.upcoming(Collections.emptyList(),0,100);}
}
