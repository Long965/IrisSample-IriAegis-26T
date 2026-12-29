package com.iritech.irissample.flash;

import com.google.gson.*;
import okhttp3.*;
import okio.Buffer;
import org.junit.*;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** Synthetic HTTP contract mocks via interceptor; no socket, real server, attendance or biometric data. */
public class FlashServerClientTest {
    private static final String ENTITY="fixture-student";
    private static final MediaType JSON=MediaType.parse("application/json");
    private static final byte[] BASE="synthetic-baseline".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    private final AtomicLong now=new AtomicLong(1000);
    private final List<OkHttpClient> transports=new ArrayList<>();
    private final List<FlashServerClient> clients=new ArrayList<>();
    private static class Reply<T> implements FlashServerClient.Listener<T> {
        final CountDownLatch done=new CountDownLatch(1);
        T value; FlashServerClient.Error error; int code;
        public void onSuccess(T value) { this.value=value; done.countDown(); }
        public void onError(FlashServerClient.Error error,int code) { this.error=error; this.code=code; done.countDown(); }
        Reply<T> await() throws InterruptedException { assertTrue("No callback",done.await(5,TimeUnit.SECONDS)); return this; }
    }
    private FlashServerClient client(Interceptor mock) { return client(mock,Runnable::run); }
    private FlashServerClient client(Interceptor mock,Executor delivery) {
        OkHttpClient transport=new OkHttpClient.Builder().addInterceptor(chain -> chain.proceed(chain.request()
                .newBuilder().header("Authorization","fixture-auth-only").build())).addInterceptor(mock).build();
        transports.add(transport);
        FlashServerClient result=new FlashServerClient(transport,HttpUrl.parse("https://flash-contract.invalid/"),delivery,now::get);
        clients.add(result); return result;
    }
    @After public void cleanup() {
        for(FlashServerClient c:clients) c.cancelAll();
        for(OkHttpClient c:transports) { c.dispatcher().executorService().shutdownNow(); c.connectionPool().evictAll(); }
    }
    private static Response response(Interceptor.Chain chain,int status,String json) {
        return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status)
                .message("fixture").body(ResponseBody.create(JSON,json)).build();
    }
    private static String challengeJson(List<FlashPalette.Color> colors) {
        JsonObject root=new JsonObject(); root.addProperty("success",true);
        root.addProperty("challenge_token","fixture-one-use-token"); root.addProperty("ttl",65);
        JsonArray array=new JsonArray();
        for(FlashPalette.Color c:colors) {
            JsonObject entry=new JsonObject(); entry.addProperty("id",c.id); entry.addProperty("name",c.name); entry.addProperty("hex",c.hex);
            JsonArray rgb=new JsonArray(); rgb.add(new JsonPrimitive(c.red)); rgb.add(new JsonPrimitive(c.green)); rgb.add(new JsonPrimitive(c.blue));
            entry.add("rgb",rgb); array.add(entry);
        }
        root.add("colors",array); return root.toString();
    }
    private FlashServerClient.Challenge challenge(FlashServerClient c) throws Exception {
        Reply<FlashServerClient.Challenge> reply=new Reply<>(); c.requestChallenge(ENTITY,reply); reply.await();
        assertNull(reply.error); assertNotNull(reply.value); return reply.value;
    }
    private static List<FlashServerClient.ColorImage> images(FlashServerClient.Challenge c) {
        List<FlashServerClient.ColorImage> result=new ArrayList<>();
        for(FlashPalette.Color color:c.colors) result.add(new FlashServerClient.ColorImage(color.id, ("synthetic-"+color.id).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return result;
    }
    private Reply<FlashServerClient.CombinedResult> verify(FlashServerClient c,FlashServerClient.Challenge challenge) throws Exception {
        Reply<FlashServerClient.CombinedResult> reply=new Reply<>();
        c.verify(challenge,ENTITY,"students","fixture-subject",FlashFixtures.BOX,BASE,images(challenge),reply); return reply.await();
    }
    @Test public void exactChallengeFieldsAndOptionalEntityQuery() throws Exception {
        for(List<FlashPalette.Color> colors:Arrays.asList(FlashFixtures.THREE,FlashFixtures.FOUR)) {
            FlashServerClient c=client(chain -> {
                assertEquals("/api/v1/liveness/challenge",chain.request().url().encodedPath());
                assertEquals(ENTITY,chain.request().url().queryParameter("entity_id"));
                assertEquals("fixture-auth-only",chain.request().header("Authorization"));
                return response(chain,200,challengeJson(colors));
            });
            FlashServerClient.Challenge value=challenge(c);
            assertEquals(colors,value.colors); assertEquals(66000,value.expiresAtMs);
        }
    }
    @Test public void missingMalformedConflictAndNoncanonicalChallengeFieldsRejected() throws Exception {
        JsonObject valid=new JsonParser().parse(challengeJson(FlashFixtures.THREE)).getAsJsonObject();
        List<String> invalid=new ArrayList<>(); invalid.add("{}"); invalid.add("[]"); invalid.add("not-json");
        for(String field:Arrays.asList("success","challenge_token","ttl","colors")) {
            JsonObject missing=new JsonParser().parse(valid.toString()).getAsJsonObject(); missing.remove(field); invalid.add(missing.toString());
        }
        for(String replacement:Arrays.asList("\"\"","\"null\"","null","3")) {
            invalid.add(valid.toString().replace("\"fixture-one-use-token\"",replacement));
        }
        for(String ttl:Arrays.asList("0","-1","66","1.5","\"65\"")) invalid.add(valid.toString().replace("\"ttl\":65","\"ttl\":"+ttl));
        invalid.add(valid.toString().replace("#FF0000","#000000"));
        invalid.add(valid.toString().replace("\"rgb\":[255,0,0]","\"rgb\":[0,0,255]"));
        invalid.add(valid.toString().replace("\"name\":\"Đỏ\"","\"name\":\"\""));
        invalid.add(challengeJson(Arrays.asList(FlashPalette.byId("red"),FlashPalette.byId("orange"),FlashPalette.byId("blue"))));
        invalid.add(challengeJson(Arrays.asList(FlashPalette.byId("red"),FlashPalette.byId("red"),FlashPalette.byId("blue"))));
        for(String json:invalid) {
            FlashServerClient c=client(chain -> response(chain,200,json)); Reply<FlashServerClient.Challenge> reply=new Reply<>();
            c.requestChallenge(null,reply); assertEquals(json,FlashServerClient.Error.INVALID_RESPONSE,reply.await().error);
        }
    }
    @Test public void expiryStartsAtRequestTimeAndExpiredChallengeIsNotUploaded() throws Exception {
        FlashServerClient delayed=client(chain -> { now.set(66000); return response(chain,200,challengeJson(FlashFixtures.THREE)); });
        Reply<FlashServerClient.Challenge> expired=new Reply<>(); delayed.requestChallenge(null,expired);
        assertEquals(FlashServerClient.Error.EXPIRED,expired.await().error);
        now.set(1000); AtomicLong uploads=new AtomicLong();
        FlashServerClient c=client(chain -> { if(chain.request().method().equals("POST")) uploads.incrementAndGet(); return response(chain,200,challengeJson(FlashFixtures.THREE)); });
        FlashServerClient.Challenge ch=challenge(c); now.set(66000);
        assertEquals(FlashServerClient.Error.EXPIRED,verify(c,ch).error); assertEquals(0,uploads.get());
    }
    @Test public void multipartFieldsOrderAndOwnedImageBytesMatchSource() throws Exception {
        AtomicReference<MultipartBody> sent=new AtomicReference<>();
        FlashServerClient c=client(chain -> {
            if(chain.request().method().equals("GET")) return response(chain,200,challengeJson(FlashFixtures.FOUR));
            assertEquals("/api/v1/verify-liveness",chain.request().url().encodedPath());
            sent.set((MultipartBody)chain.request().body());
            return response(chain,200,"{\"success\":true,\"is_matched\":true,\"metrics\":{\"shift_score\":1.23}}");
        });
        FlashServerClient.Challenge ch=challenge(c); now.set(2300);
        List<FlashServerClient.ColorImage> flash=images(ch);
        byte[] mutable="owned-original".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        flash.set(0,new FlashServerClient.ColorImage(ch.colors.get(0).id,mutable)); Arrays.fill(mutable,(byte)'x');
        Reply<FlashServerClient.CombinedResult> reply=new Reply<>();
        c.verify(ch,ENTITY,"students","fixture-subject",FlashFixtures.BOX,BASE,flash,reply);
        assertTrue(reply.await().value.combinedMatched); assertEquals(1.23,reply.value.shift,0);
        MultipartBody body=sent.get(); assertEquals(13,body.size());
        String[] names={"entity_id","folder","challenge_token","bbox_x","bbox_y","bbox_w","bbox_h","baseline_file","subject_id","flash_files","flash_files","flash_files","flash_files"};
        for(int i=0;i<names.length;i++) assertTrue(body.part(i).headers().get("Content-Disposition").contains("name=\""+names[i]+"\""));
        Buffer payload=new Buffer(); body.part(9).body().writeTo(payload); assertEquals("owned-original",payload.readUtf8());
        for(int i=0;i<4;i++) assertTrue(body.part(9+i).headers().get("Content-Disposition").contains("filename=\"flash_"+i+".jpg\""));
    }
    @Test public void wrongOrderEntityCountAndTooFastAreNotSent() throws Exception {
        AtomicLong uploads=new AtomicLong();
        FlashServerClient c=client(chain -> { if(chain.request().method().equals("POST")) uploads.incrementAndGet(); return response(chain,200,challengeJson(FlashFixtures.THREE)); });
        FlashServerClient.Challenge ch=challenge(c);
        assertEquals(FlashServerClient.Error.INVALID_REQUEST,verify(c,ch).error); now.set(2300);
        List<FlashServerClient.ColorImage> reversed=images(ch); Collections.reverse(reversed);
        Reply<FlashServerClient.CombinedResult> order=new Reply<>(); c.verify(ch,ENTITY,"students",null,FlashFixtures.BOX,BASE,reversed,order);
        assertEquals(FlashServerClient.Error.INVALID_REQUEST,order.await().error);
        Reply<FlashServerClient.CombinedResult> entity=new Reply<>(); c.verify(ch,"other","students",null,FlashFixtures.BOX,BASE,images(ch),entity);
        assertEquals(FlashServerClient.Error.INVALID_REQUEST,entity.await().error);
        Reply<FlashServerClient.CombinedResult> missing=new Reply<>(); c.verify(ch,ENTITY,"students",null,FlashFixtures.BOX,BASE,Collections.emptyList(),missing);
        assertEquals(FlashServerClient.Error.INVALID_REQUEST,missing.await().error); assertEquals(0,uploads.get());
    }
    @Test public void tokenConsumedOnceAnd403CannotBecomeSuccess() throws Exception {
        AtomicLong uploads=new AtomicLong();
        FlashServerClient c=client(chain -> {
            if(chain.request().method().equals("GET")) return response(chain,200,challengeJson(FlashFixtures.THREE));
            uploads.incrementAndGet(); return response(chain,403,"{\"success\":false}");
        });
        FlashServerClient.Challenge ch=challenge(c); now.set(2300);
        Reply<FlashServerClient.CombinedResult> first=verify(c,ch); assertEquals(FlashServerClient.Error.HTTP,first.error); assertEquals(403,first.code);
        assertEquals(FlashServerClient.Error.INVALID_REQUEST,verify(c,ch).error); assertEquals(1,uploads.get());
    }
    @Test public void http200IsNotPassWithoutValidCombinedResponse() throws Exception {
        for(String raw:Arrays.asList("{}","{\"success\":true}","{\"success\":\"true\"}","{\"success\":true,\"is_matched\":true,\"metrics\":{\"shift_score\":\"NaN\"}}")) {
            now.set(1000); FlashServerClient c=client(chain -> response(chain,200,chain.request().method().equals("GET")?challengeJson(FlashFixtures.THREE):raw));
            FlashServerClient.Challenge ch=challenge(c); now.set(2300);
            assertEquals(FlashServerClient.Error.INVALID_RESPONSE,verify(c,ch).error);
        }
        now.set(1000); FlashServerClient negative=client(chain -> response(chain,200,chain.request().method().equals("GET")?challengeJson(FlashFixtures.THREE):"{\"success\":false}"));
        FlashServerClient.Challenge ch=challenge(negative); now.set(2300); assertFalse(verify(negative,ch).value.combinedMatched);
    }
    @Test public void timeoutAndHttpErrorsAreReportedWithoutRetry() throws Exception {
        for(int status:new int[]{400,401,403,404,500,503}) {
            FlashServerClient c=client(chain -> response(chain,status,"{}")); Reply<FlashServerClient.Challenge> reply=new Reply<>(); c.requestChallenge(null,reply);
            assertEquals(FlashServerClient.Error.HTTP,reply.await().error); assertEquals(status,reply.code);
        }
        AtomicLong calls=new AtomicLong();
        FlashServerClient timeout=client(chain -> { calls.incrementAndGet(); throw new SocketTimeoutException("fixture"); });
        Reply<FlashServerClient.Challenge> reply=new Reply<>(); timeout.requestChallenge(null,reply);
        assertEquals(FlashServerClient.Error.NETWORK,reply.await().error); assertEquals(1,calls.get());
    }
    @Test public void cancellationSuppressesAlreadyQueuedCallbacks() throws Exception {
        BlockingQueue<Runnable> queue=new LinkedBlockingQueue<>();
        FlashServerClient c=client(chain -> response(chain,200,challengeJson(FlashFixtures.THREE)),queue::add);
        Reply<FlashServerClient.Challenge> reply=new Reply<>(); c.requestChallenge(null,reply);
        Runnable delivery=queue.poll(5,TimeUnit.SECONDS); assertNotNull(delivery);
        c.cancelAll(); delivery.run(); assertEquals(1,reply.done.getCount());
    }
    @Test public void cancellationStopsInflightRequestAndAllowsNewGeneration() throws Exception {
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicLong calls=new AtomicLong();
        FlashServerClient c=client(chain -> {
            if(calls.incrementAndGet()==1) { entered.countDown(); try { if(!release.await(5,TimeUnit.SECONDS)) throw new IOException("fixture timeout"); } catch(InterruptedException e) { throw new IOException(e); } }
            return response(chain,200,challengeJson(FlashFixtures.THREE));
        });
        Reply<FlashServerClient.Challenge> old=new Reply<>(); c.requestChallenge(null,old);
        assertTrue(entered.await(5,TimeUnit.SECONDS)); c.cancelAll(); release.countDown();
        Reply<FlashServerClient.Challenge> fresh=new Reply<>(); c.requestChallenge(null,fresh);
        assertNotNull(fresh.await().value); assertFalse(old.done.await(100,TimeUnit.MILLISECONDS));
    }
    @Test public void noDefaultUrlOrCleartextProductionTransport() {
        OkHttpClient transport=new OkHttpClient(); transports.add(transport);
        assertThrows(IllegalArgumentException.class,() -> new FlashServerClient(transport,null,Runnable::run,now::get));
        assertThrows(IllegalArgumentException.class,() -> new FlashServerClient(transport,HttpUrl.parse("http://fixture.invalid/"),Runnable::run,now::get));
        assertThrows(IllegalArgumentException.class,() -> new FlashServerClient(transport,HttpUrl.parse("https://fixture.invalid/api/v1/"),Runnable::run,now::get));
    }
    @Test public void cancellingAlsoRevokesPreviouslyDeliveredChallenge() throws Exception {
        FlashServerClient c=client(chain -> response(chain,200,challengeJson(FlashFixtures.THREE)));
        FlashServerClient.Challenge ch=challenge(c); now.set(2300); c.cancelAll();
        assertEquals(FlashServerClient.Error.INVALID_REQUEST,verify(c,ch).error);
    }
    @Test public void expiryDuringVerifyResponseCannotBeAccepted() throws Exception {
        FlashServerClient c=client(chain -> {
            if(chain.request().method().equals("GET")) return response(chain,200,challengeJson(FlashFixtures.THREE));
            now.set(66000); return response(chain,200,"{\"success\":true,\"is_matched\":true,\"metrics\":{\"shift_score\":2}}");
        });
        FlashServerClient.Challenge ch=challenge(c); now.set(2300);
        assertEquals(FlashServerClient.Error.EXPIRED,verify(c,ch).error);
    }
}
