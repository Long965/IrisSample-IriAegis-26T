package com.iritech.irissample;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AttendancePdfSnapshotTest {
    private AttendancePdfSnapshot snapshot(List<AttendancePdfSnapshot.Row> rows,String school){return new AttendancePdfSnapshot(
            "12345678-1234-1234-1234-123456789abc","DEMO","Synthetic course",school,"",null,null,"fixture",
            AttendancePdfSnapshot.Source.SERVER_SESSIONS,1,20,rows);}
    @Test public void digestIncludesAllCountsAndTitlesAndIgnoresInputRowOrder(){
        var a=new AttendancePdfSnapshot.Row("A","",5,4,1,0,0);var b=new AttendancePdfSnapshot.Row("B","",5,3,0,0,2);
        assertEquals(snapshot(Arrays.asList(a,b),"").dataDigest(),snapshot(Arrays.asList(b,a),"").dataDigest());
        assertNotEquals(snapshot(Arrays.asList(a,b),"").dataDigest(),snapshot(Arrays.asList(a,b),"Another issuer").dataDigest());
        assertTrue(snapshot(Arrays.asList(a,b),"").warning(a));assertFalse(snapshot(Arrays.asList(a,b),"").warning(b));
        assertTrue(snapshot(Arrays.asList(a,b),"").qrPayload().startsWith("IRIAEGIS-REPORT:1:"));
    }
    @Test public void invalidDatesTotalsDuplicatesAndNonfiniteThresholdAreRejected(){
        assertThrows(IllegalArgumentException.class,()->AttendancePdfSnapshot.date("2026-02-29"));
        assertEquals("2024-02-29",AttendancePdfSnapshot.date("2024-02-29"));
        assertThrows(IllegalArgumentException.class,()->new AttendancePdfSnapshot.Row("A","",2,2,1,0,0));
        var a=new AttendancePdfSnapshot.Row("A","",0,0,0,0,0);assertNull(a.percent());
        assertThrows(IllegalArgumentException.class,()->snapshot(Arrays.asList(a,a),""));
    }
}
