package com.iritech.irissample.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.google.gson.JsonParser;
import org.junit.Test;

public class ReportJobTest {
    private static com.google.gson.JsonObject json(String s) {
        return new JsonParser().parse(s).getAsJsonObject();
    }

    @Test public void requiresPositiveSmtpConfirmationForEachRecipient() {
        String response = "{'status':'finished','result':{'smtp_status':'sent','sent_count':2,'recipient_count':2}}";
        org.junit.Assert.assertTrue(ReportJob.delivered(json(response), 2));
        org.junit.Assert.assertFalse(ReportJob.delivered(json(response), 3));
        org.junit.Assert.assertFalse(ReportJob.delivered(json(response.replace("'sent'", "'partial'")), 2));
        org.junit.Assert.assertFalse(ReportJob.delivered(json(response.replace("'sent'", "'simulated_no_smtp_config'")), 2));
        org.junit.Assert.assertFalse(ReportJob.delivered(json("{'status':'finished'}"), 2));
        org.junit.Assert.assertFalse(ReportJob.delivered(null, 1));
    }

    @Test public void readsJobIdFromAcceptedReply() {
        assertEquals("abc", ReportJob.jobId(json("{\"job_id\":\"abc\",\"status\":\"queued\",\"message\":\"ok\"}")));
        assertEquals("", ReportJob.jobId(json("{}")));
        assertEquals("", ReportJob.jobId(null));
    }

    @Test public void mapsContractJobStatuses() {
        for (String pending : new String[]{"queued", "started", "deferred", "scheduled"})
            assertEquals(ReportJob.State.PENDING, ReportJob.state(json("{\"status\":\"" + pending + "\"}")));
        assertEquals(ReportJob.State.DONE, ReportJob.state(json("{\"status\":\"finished\"}")));
        for (String failed : new String[]{"failed", "stopped", "canceled"})
            assertEquals(ReportJob.State.FAILED, ReportJob.state(json("{\"status\":\"" + failed + "\"}")));
    }

    @Test public void convertsAppDatesToContractFormat() {
        assertEquals("2026-12-09", ReportJob.isoDate("09/12/2026"));
        assertEquals("2026-12-09", ReportJob.isoDate("2026-12-09"));
        assertNull(ReportJob.isoDate("9/12/26"));
        assertNull(ReportJob.isoDate(null));
    }
}
