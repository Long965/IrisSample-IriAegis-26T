package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class DynamicQrProtocolTest {
    @Test public void scannerAcceptsOnlyBoundedAttendanceTickets(){
        String token="a".repeat(32);assertEquals(token,DynamicQrProtocol.parse(DynamicQrProtocol.PREFIX+token));
        for(String bad:new String[]{null,"https://example.invalid/",DynamicQrProtocol.PREFIX+"short",DynamicQrProtocol.PREFIX+"a".repeat(769),
                "IRIAEGIS-REPORT:1:"+token,DynamicQrProtocol.PREFIX+token+"\n",DynamicQrProtocol.PREFIX+token+"/"})
            assertThrows(IllegalArgumentException.class,()->DynamicQrProtocol.parse(bad));
    }
    @Test public void deadlinesUseRoundTripAndRejectExpiredOverflowOrUnboundedWindows(){
        assertEquals(20000,DynamicQrProtocol.deadline(100000,120000,0,250,15000,30000));
        for(long[] c:new long[][]{{1,15000,0,0},{1,30002,0,0},{1,20001,0,20000},{1,20001,10,5},{1,20001,Long.MAX_VALUE-2,Long.MAX_VALUE-1}})
            assertThrows(IllegalArgumentException.class,()->DynamicQrProtocol.deadline(c[0],c[1],c[2],c[3],15000,30000));
    }
    @Test public void capabilityRequiresActualEnabledVerifierAndCaptureContract(){
        var c=new DynamicQrProtocol.Capabilities();c.enabled=true;c.protocol=DynamicQrProtocol.PROTOCOL;
        c.capture_contract=DynamicQrProtocol.CAPTURE;assertFalse(DynamicQrProtocol.supported(c));c.verification_contract=DynamicQrProtocol.VERIFICATION;
        assertFalse(DynamicQrProtocol.supported(c));c.context_contract=AttendanceContextPolicy.CONTRACT;
        assertTrue(DynamicQrProtocol.supported(c));c.enabled=false;assertFalse(DynamicQrProtocol.supported(c));
    }
    @Test public void ticketBindsCourseSessionVersionAndTtl(){
        var t=new DynamicQrProtocol.Ticket();t.protocol=DynamicQrProtocol.PROTOCOL;t.subject_id="C";t.session_id="S";t.session_version=3;
        t.ticket="a".repeat(32);t.server_time_ms=100000;t.expires_at_ms=120000;
        assertEquals(20100,DynamicQrProtocol.validateTicket(t,"C","S",3,100,200));
        assertThrows(IllegalArgumentException.class,()->DynamicQrProtocol.validateTicket(t,"OTHER","S",3,100,200));
        assertThrows(IllegalArgumentException.class,()->DynamicQrProtocol.validateTicket(t,"C","S",4,100,200));
    }
    @Test public void exchangeAndReceiptCannotSubstituteAnotherStudentOrOperation(){
        String event="11111111-2222-3333-4444-555555555555";
        var e=new DynamicQrProtocol.Exchange();e.protocol=DynamicQrProtocol.PROTOCOL;e.verification_contract=DynamicQrProtocol.VERIFICATION;
        e.student_id="OWN";e.subject_id="C";e.session_id="S";e.exchange_id="aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";e.client_event_id=event;
        e.server_time_ms=1;e.expires_at_ms=120001;
        e.context_policy=new AttendanceContextPolicy.RemotePolicy();e.context_policy.contract=AttendanceContextPolicy.CONTRACT;e.context_policy.version=1;
        e.context_policy.bssids=new java.util.ArrayList<>();e.context_policy.mode=AttendanceContextPolicy.Mode.OFF;
        assertEquals(120000,DynamicQrProtocol.validateExchange(e,"OWN",event,0,10));
        assertThrows(IllegalArgumentException.class,()->DynamicQrProtocol.validateExchange(e,"OTHER",event,0,10));
        var r=new DynamicQrProtocol.Receipt();r.protocol=e.protocol;r.verification_contract=e.verification_contract;r.student_id=e.student_id;
        r.subject_id=e.subject_id;r.session_id=e.session_id;r.exchange_id=e.exchange_id;r.client_event_id=e.client_event_id;r.recorded=true;r.method="QR_FACE";r.status="LATE";
        DynamicQrProtocol.validateReceipt(r,e);r.student_id="OTHER";assertThrows(IllegalArgumentException.class,()->DynamicQrProtocol.validateReceipt(r,e));
        r.student_id=e.student_id;r.verification_contract=null;assertThrows(IllegalArgumentException.class,()->DynamicQrProtocol.validateReceipt(r,e));
    }
}
