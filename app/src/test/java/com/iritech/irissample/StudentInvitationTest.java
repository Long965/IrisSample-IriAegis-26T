package com.iritech.irissample;

import com.google.gson.JsonObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class StudentInvitationTest {
    @Test public void onlyExplicitConfirmationMeansSent() {
        JsonObject data = new JsonObject();
        assertEquals(ServerFaceRequest.REGISTRATION_SUCCESS, StudentInvitation.message(data));
        for (String value : new String[]{"mail_failed", "no_email", "conflict", "not_configured", "failed", "unknown", null}) {
            data.addProperty("invitation_status", value);
            assertNotEquals(StudentInvitation.SENT, StudentInvitation.message(data));
            assertNotEquals(ServerFaceRequest.REGISTRATION_SUCCESS, StudentInvitation.message(data));
        }
        data.addProperty("invitation_status", "sent");
        assertEquals(StudentInvitation.SENT, StudentInvitation.message(data));
    }
}
