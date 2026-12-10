package com.iritech.irissample.sync.api;
import com.google.gson.JsonObject;
import com.iritech.irissample.sync.model.*;
import java.util.*;
import okhttp3.*;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import org.junit.Test;
import static org.junit.Assert.*;
public class RevisionCapabilityTest {
    private SyncPushRequest request(){SyncChange c=new SyncChange("1","synthetic-student","students","UPDATE",new JsonObject(),1);c.setExpectedSeq(7L);return new SyncPushRequest("synthetic-device",Collections.singletonList(c));}
    @Test public void missingServerCapabilityStopsBeforeAnyPush() throws Exception {
        List<String> paths=new ArrayList<>();RetrofitSyncApi api=api(paths,false);
        assertThrows(SyncApiException.class,()->api.push(request()));
        assertEquals(Collections.singletonList("/api/v1/sync/revision-capabilities"),paths);
    }
    @Test public void validCapabilityPrecedesVersionedPush() throws Exception {
        List<String> paths=new ArrayList<>();assertTrue(api(paths,true).push(request()).isSuccess());
        assertEquals(Arrays.asList("/api/v1/sync/revision-capabilities","/api/v1/sync/push"),paths);
    }
    private RetrofitSyncApi api(List<String> paths,boolean supported){
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{String path=chain.request().url().encodedPath();paths.add(path);
            String body=path.endsWith("capabilities")?(supported?"{\"enabled\":true,\"contract\":\"IRIAEGIS_SYNC_REVISION_V1\"}":"{}"):
                "{\"success\":true,\"synced_change_ids\":[\"1\"],\"student_versions\":{\"synthetic-student\":8}}";
            return new okhttp3.Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(supported?200:404).message("Synthetic").body(ResponseBody.create(MediaType.parse("application/json"),body)).build();
        }).build();
        return new RetrofitSyncApi(new Retrofit.Builder().baseUrl("http://localhost/").client(client).addConverterFactory(GsonConverterFactory.create()).build().create(SyncApiService.class));
    }
}
