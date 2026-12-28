package com.iritech.irissample.sync.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.iritech.irissample.network.ApiError;
import com.iritech.irissample.sync.data.InMemorySyncPrefs;
import com.iritech.irissample.sync.model.CheckinFaceResponse;
import com.iritech.irissample.sync.model.SyncPullResponse;
import com.iritech.irissample.sync.util.MultipartHelper;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.ResponseBody;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class SyncHttpContractTest {
    @Test
    public void pullUsesDocumentedCursorAndFlatResponse() throws Exception {
        final String[] path = new String[1];
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            path[0] = chain.request().url().toString();
            return new okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(ResponseBody.create(MediaType.parse("application/json"),
                            "{\"new_seq\":7,\"has_more\":false,\"changes\":[]}"))
                    .build();
        }).build();
        SyncApiService service = new Retrofit.Builder()
                .baseUrl("http://localhost:5000/")
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build().create(SyncApiService.class);

        Response<SyncPullResponse> response = service.pullChanges(5, 100).execute();

        assertTrue(response.isSuccessful());
        assertEquals(7, response.body().getNewSeq());
        assertEquals("http://localhost:5000/api/v1/sync/pull?format=flat&after_seq=5&limit=100", path[0]);
    }

    @Test
    public void parsesStructuredBackendError() {
        Response<?> response = Response.error(422, ResponseBody.create(
                MediaType.parse("application/json"),
                "{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"Invalid student\"}}"));
        assertEquals("VALIDATION_ERROR: Invalid student", ApiError.message(response));
    }

    @Test
    public void onlineFaceEndpointsSendMultipartImagesWithoutEmbeddings() throws Exception {
        File image = Files.createTempFile("server-face-contract", ".jpg").toFile();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(5000);
            Future<List<String>> captured = executor.submit(() -> {
                List<String> requests = new ArrayList<>();
                requests.add(receiveMultipart(server, "{\"student_id\":\"TEST-SV\",\"matched\":true}"));
                requests.add(receiveMultipart(server, "{\"student_id\":\"TEST-SV\"}"));
                return requests;
            });
            Files.write(image.toPath(), new byte[]{1, 2, 3});
            InMemorySyncPrefs prefs = new InMemorySyncPrefs();
            prefs.setServerUrl("http://127.0.0.1:" + server.getLocalPort());
            SyncApiService service = SyncApiFactory.createService(prefs);
            Response<CheckinFaceResponse> checkin = service.checkinFaceOnline(
                    MultipartHelper.createTextBody("TEST-SV"), MultipartHelper.createTextBody("TEST-MON"),
                    MultipartHelper.createTextBody("08:15:00"), MultipartHelper.createTextBody("2026-11-30"),
                    MultipartHelper.createTextBody("test-uuid"), MultipartHelper.prepareImagePart("image", image)).execute();
            Response<JsonObject> registration = service.registerStudentOnline(
                    MultipartHelper.createTextBody("TEST-SV"), MultipartHelper.createTextBody("Test Student"),
                    MultipartHelper.createTextBody(""), MultipartHelper.createTextBody(""), null,
                    MultipartHelper.createTextBody("test-credential"), MultipartHelper.createTextBody("05/09/2004"),
                    MultipartHelper.prepareImagePart("photo", image)).execute();

            assertEquals(201, checkin.code());
            assertTrue(checkin.body().isMatched());
            assertEquals(201, registration.code());
            assertEquals("TEST-SV", registration.body().get("student_id").getAsString());
            List<String> requests = captured.get(5, TimeUnit.SECONDS);
            assertEquals(2, requests.size());
            assertTrue(requests.get(0).startsWith("POST /api/v1/attendance/face HTTP/1.1\nmultipart/form-data; boundary="));
            assertTrue(requests.get(0).contains("name=\"image\"; filename="));
            assertTrue(requests.get(0).contains("name=\"checkin_date\""));
            assertTrue(requests.get(0).contains("name=\"uuid\""));
            assertTrue(requests.get(1).startsWith("POST /api/v1/students HTTP/1.1\nmultipart/form-data; boundary="));
            assertTrue(requests.get(1).contains("name=\"photo\"; filename="));
            assertTrue(requests.get(1).contains("name=\"date_of_birth\""));
            assertTrue(requests.get(1).contains("05/09/2004"));
            assertTrue(requests.get(1).contains("name=\"full_name\""));
            assertTrue(requests.get(1).contains("name=\"checkin_password\""));
            for (String request : requests) {
                assertTrue(request.contains("Content-Type: image/jpeg"));
                assertFalse(request.contains("face_embedding"));
            }
        } finally {
            SyncApiFactory.clearCache();
            executor.shutdownNow();
            Files.deleteIfExists(image.toPath());
        }
    }

    private static String receiveMultipart(ServerSocket server, String json) throws Exception {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(5000);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
            String requestLine = reader.readLine();
            String contentType = "";
            int length = 0;
            for (String header = reader.readLine(); header != null && !header.isEmpty(); header = reader.readLine()) {
                String name = header.substring(0, header.indexOf(':')).toLowerCase(Locale.ROOT);
                String value = header.substring(header.indexOf(':') + 1).trim();
                if (name.equals("content-type")) contentType = value;
                if (name.equals("content-length")) length = Integer.parseInt(value);
            }
            char[] body = new char[length];
            for (int offset = 0; offset < length; ) {
                int read = reader.read(body, offset, length - offset);
                if (read < 0) throw new java.io.EOFException("Incomplete multipart request");
                offset += read;
            }
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            String response = "HTTP/1.1 201 Created\r\nContent-Type: application/json\r\nContent-Length: "
                    + bytes.length + "\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(bytes);
            return requestLine + "\n" + contentType + "\n" + new String(body);
        }
    }
}
