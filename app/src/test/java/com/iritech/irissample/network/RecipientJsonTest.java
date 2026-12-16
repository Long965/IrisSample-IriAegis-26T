package com.iritech.irissample.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iritech.irissample.model.EmailRecipient;
import java.util.List;
import org.junit.Test;

public class RecipientJsonTest {
    private static JsonObject json(String s) { return new JsonParser().parse(s).getAsJsonObject(); }

    @Test public void readsContractRecordAndList() {
        List<EmailRecipient> items = RecipientJson.list(json("{\"items\":["
                + "{\"email_id\":7,\"subject_id\":\"IT001\",\"email_address\":\"a@x.vn\",\"recipient_name\":\"Phòng\",\"is_selected\":true},"
                + "{\"email_address\":\"b@x.vn\",\"recipient_name\":null},{\"subject_id\":\"IT001\"}],\"total\":3}"));
        assertEquals(2, items.size());
        assertEquals(7, items.get(0).getEmailId());
        assertTrue(items.get(0).isSelected());
        assertEquals("Phòng", items.get(0).getRecipientName());
        assertEquals(0, items.get(1).getEmailId());
        assertFalse(items.get(1).isSelected());
        assertEquals("", items.get(1).getRecipientName());
        assertEquals(0, RecipientJson.list(null).size());
        assertNull(RecipientJson.record(json("{}")));
    }

    @Test public void buildsInputBody() {
        EmailRecipient r = new EmailRecipient();
        r.setEmailAddress("a@x.vn");
        r.setRecipientName("Phòng");
        r.setSelected(true);
        JsonObject body = RecipientJson.input(r);
        assertEquals("a@x.vn", body.get("email_address").getAsString());
        assertTrue(body.get("is_selected").getAsBoolean());
    }
}
