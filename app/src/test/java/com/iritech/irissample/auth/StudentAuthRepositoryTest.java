package com.iritech.irissample.auth;

import okhttp3.*;
import org.junit.Test;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

/** Mock HTTP contract checks, with no device, network server or persisted credential. */
public class StudentAuthRepositoryTest {
    private static final String STUDENT = "{\"account_id\":\"A\",\"student_id\":\"S\","
            + "\"email\":\"student@example.invalid\",\"full_name\":\"Student\",\"role\":\"STUDENT\"}";
    private static final String STAFF = "{\"admin_id\":\"A\",\"email\":\"staff@example.invalid\","
            + "\"full_name\":\"Staff\",\"role\":\"ADMIN\"}";

    private AuthRepository repository(String loginIdentity, String meIdentity) {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean login = chain.request().url().encodedPath().endsWith("/login");
            String body = login ? "{\"access_token\":\"mock-access\",\"refresh_token\":\"mock-refresh\","
                    + loginIdentity + "}" : "{" + meIdentity + "}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("mock").body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
        AuthApi api = new Retrofit.Builder().baseUrl("http://127.0.0.1/").client(client)
                .callbackExecutor(Runnable::run).addConverterFactory(GsonConverterFactory.create())
                .build().create(AuthApi.class);
        return new AuthRepository(null, api);
    }

    private boolean login(AuthRepository repository) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean success = new AtomicBoolean();
        repository.login("student@example.invalid", "mock-password", new AuthRepository.LoginCallback() {
            public void onSuccess(LoginResponse body) { success.set(true); done.countDown(); }
            public void onError(String ignored) { done.countDown(); }
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        return success.get();
    }

    private boolean me(AuthRepository repository) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean success = new AtomicBoolean();
        repository.getCurrentUser(new AuthRepository.MeCallback() {
            public void onSuccess(MeResponse body) { success.set(true); done.countDown(); }
            public void onError(String ignored) { done.countDown(); }
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        return success.get();
    }

    @Test public void studentIdentityCanBeVerifiedWithoutStaffProjection() throws Exception {
        AuthRepository repo = repository("\"student\":" + STUDENT, "\"student\":" + STUDENT);
        assertTrue(login(repo)); assertTrue(me(repo));
        assertNotNull(repo.getAccessToken());
        repo.discard(); assertNull(repo.getAccessToken()); assertNull(repo.getRefreshToken());
        assertFalse(me(repo));
    }

    private static final class FaceStep implements AuthRepository.LoginCallback {
        final CountDownLatch done = new CountDownLatch(1);
        String result;
        @Override public void onFaceRequired(String id) { result = "face-" + id; done.countDown(); }
        @Override public void onError(String message) { result = "error"; done.countDown(); }
        @Override public void onSuccess(LoginResponse body) { result = "success"; done.countDown(); }
        void expect(String phase) throws Exception {
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(phase, result);
        }
    }

    private AuthRepository staffChallenge(String verification, AtomicBoolean imageSent) {
        OkHttpClient client = new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            String body;
            switch (request.url().encodedPath()) {
                case "/api/v1/auth/login":
                    body = "{\"requires_face_verification\":true,\"face_verify_token\":\"challenge\","
                            + "\"admin\":" + STAFF + "}";
                    break;
                case "/api/v1/auth/face-verify":
                    MultipartBody form = (MultipartBody) request.body();
                    imageSent.set("Bearer challenge".equals(request.header("Authorization"))
                            && "POST".equals(request.method()) && form.size() == 1
                            && form.part(0).headers().get("Content-Disposition").contains("name=\"image\"")
                            && form.part(0).body().contentLength() == 3);
                    body = verification;
                    break;
                case "/api/v1/auth/me":
                    body = "Bearer final".equals(request.header("Authorization"))
                            ? "{\"admin\":" + STAFF + "}" : "{}";
                    break;
                default: throw new java.io.IOException("Unexpected endpoint");
            }
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("mock").body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
        return new AuthRepository(null, new Retrofit.Builder().baseUrl("http://127.0.0.1/").client(client)
                .callbackExecutor(Runnable::run).addConverterFactory(GsonConverterFactory.create())
                .build().create(AuthApi.class));
    }

    @Test public void onlyMatchedStaffCanExchangeTheTemporaryChallenge() throws Exception {
        String valid = "{\"verified\":true,\"matched\":true,\"status\":\"MATCHED\",\"admin_id\":\"A\","
                + "\"access_token\":\"final\",\"refresh_token\":\"refresh\",\"admin\":" + STAFF + "}";
        for (String reply : new String[]{valid, valid.replace("true", "false"),
                valid.replace("MATCHED", "REJECTED"), valid.replace("\"A\"", "\"B\""),
                valid.replace("ADMIN", "SUPER_ADMIN"), valid.replace("final", "challenge")}) {
            AtomicBoolean sent = new AtomicBoolean();
            AuthRepository repository = staffChallenge(reply, sent);
            FaceStep login = new FaceStep();
            repository.login("staff@example.invalid", "mock-password", login);
            login.expect("face-A");
            assertNull(repository.getAccessToken());
            assertNull(repository.getRefreshToken());
            assertFalse(me(repository));
            FaceStep verify = new FaceStep();
            repository.verifyFace(new byte[]{1, 2, 3}, verify);
            verify.expect(reply.equals(valid) ? "success" : "error");
            assertTrue(sent.get());
            assertEquals(reply.equals(valid), me(repository));
            if (!reply.equals(valid)) {
                assertNull(repository.getAccessToken());
                assertNull(repository.getRefreshToken());
            }
        }
    }

    @Test public void discardedChallengeCannotSubmitAnImage() throws Exception {
        AtomicBoolean sent = new AtomicBoolean();
        AuthRepository repository = staffChallenge("{}", sent);
        FaceStep login = new FaceStep();
        repository.login("staff@example.invalid", "mock-password", login);
        login.expect("face-A");
        repository.discard();
        FaceStep verify = new FaceStep();
        repository.verifyFace(new byte[]{1, 2, 3}, verify);
        verify.expect("error");
        assertFalse(sent.get());
    }

    @Test public void changedStudentAccountOrStudentOrEmailIsRejected() throws Exception {
        for (String changed : new String[] { STUDENT.replace("\"A\"", "\"B\""),
                STUDENT.replace("\"S\"", "\"OTHER\""), STUDENT.replace("student@", "other@") }) {
            AuthRepository repo = repository("\"student\":" + STUDENT, "\"student\":" + changed);
            assertTrue(login(repo)); assertFalse(me(repo)); assertNull(repo.getAccessToken());
        }
    }

    @Test public void ambiguousAndInvalidStudentLoginCannotStoreTokens() throws Exception {
        for (String identity : new String[] { "\"student\":" + STUDENT + ",\"admin\":" + STAFF,
                "\"student\":" + STUDENT.replace("STUDENT", "ADMIN"),
                "\"student\":" + STUDENT.replace("\"S\"", "\"\""), "\"student\":{}" }) {
            AuthRepository repo = repository(identity, "\"student\":" + STUDENT);
            assertFalse(login(repo)); assertNull(repo.getAccessToken());
        }
    }

    @Test public void principalCannotSwitchNamespacesDuringVerification() throws Exception {
        for (boolean studentLogin : new boolean[] { true, false }) {
            AuthRepository repo = repository(studentLogin ? "\"student\":" + STUDENT : "\"admin\":" + STAFF,
                    studentLogin ? "\"admin\":" + STAFF : "\"student\":" + STUDENT);
            assertTrue(login(repo)); assertFalse(me(repo)); assertNull(repo.getRefreshToken());
        }
    }

    @Test public void ambiguousMeAndStaffRoleChangeAreRejected() throws Exception {
        AuthRepository repo = repository("\"student\":" + STUDENT,
                "\"student\":" + STUDENT + ",\"admin\":" + STAFF);
        assertTrue(login(repo)); assertFalse(me(repo));
        repo = repository("\"admin\":" + STAFF, "\"admin\":" + STAFF.replace("ADMIN", "SUPER_ADMIN"));
        assertTrue(login(repo)); assertFalse(me(repo));
    }
}
