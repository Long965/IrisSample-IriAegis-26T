package com.iritech.irissample.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iritech.irissample.model.EmailRecipient;

import java.util.ArrayList;
import java.util.List;

/** Maps EmailRecipientRecord / EmailRecipientList of the API contract to the app model. */
public final class RecipientJson {
    private RecipientJson() {}

    public static EmailRecipient record(JsonObject item) {
        if (item == null) return null;
        String email = text(item, "email_address");
        if (email.isEmpty()) return null;
        EmailRecipient recipient = new EmailRecipient();
        JsonElement id = item.get("email_id");
        recipient.setEmailId(id != null && id.isJsonPrimitive() && id.getAsJsonPrimitive().isNumber()
                ? id.getAsInt() : 0);
        recipient.setSubjectId(text(item, "subject_id"));
        recipient.setEmailAddress(email);
        recipient.setRecipientName(text(item, "recipient_name"));
        JsonElement selected = item.get("is_selected");
        recipient.setSelected(selected != null && selected.isJsonPrimitive() && selected.getAsBoolean());
        return recipient;
    }

    public static List<EmailRecipient> list(JsonObject body) {
        List<EmailRecipient> result = new ArrayList<>();
        JsonElement items = body == null ? null : body.get("items");
        if (items == null || !items.isJsonArray()) return result;
        JsonArray array = items.getAsJsonArray();
        for (JsonElement element : array) {
            EmailRecipient recipient = element.isJsonObject() ? record(element.getAsJsonObject()) : null;
            if (recipient != null) result.add(recipient);
        }
        return result;
    }

    public static JsonObject input(EmailRecipient recipient) {
        JsonObject body = new JsonObject();
        body.addProperty("email_address", recipient.getEmailAddress());
        body.addProperty("recipient_name", recipient.getRecipientName());
        body.addProperty("is_selected", recipient.isSelected());
        return body;
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString().trim() : "";
    }
}
