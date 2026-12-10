package com.iritech.irissample;
import com.google.gson.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class StudentConflictMergeTest {
    private JsonObject fields(String name,String email){JsonObject f=new JsonObject();f.addProperty("full_name",name);f.addProperty("email",email);f.add("phone",JsonNull.INSTANCE);return f;}
    @Test public void independentChangesCombineAndSameFieldRetainsLocalForReview(){
        JsonObject base=fields("Original","old@example.invalid"),local=fields("Local edit","old@example.invalid"),server=fields("Original","new@example.invalid");
        JsonObject merged=StudentConflictMerge.suggest(base,local,server);
        assertEquals("Local edit",merged.get("full_name").getAsString());assertEquals("new@example.invalid",merged.get("email").getAsString());
        server.addProperty("full_name","Other device");assertEquals("Local edit",StudentConflictMerge.suggest(base,local,server).get("full_name").getAsString());
    }
    @Test public void unknownBaseNeverSilentlySelectsRemoteAndNullsArePreserved(){
        JsonObject merged=StudentConflictMerge.suggest(null,fields("Local","a@example.invalid"),fields("Remote","b@example.invalid"));
        assertEquals("Local",merged.get("full_name").getAsString());assertTrue(merged.get("phone").isJsonNull());assertEquals(3,merged.size());
    }
}
