package com.iritech.irissample.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import okhttp3.ResponseBody;
import org.junit.Test;
import retrofit2.Response;

public class ApiErrorTest {
    @Test public void readsNestedErrorResponse() {
        ApiError.Parsed e = ApiError.parse(
                "{\"error\":{\"code\":\"VALIDATION_ERROR\",\"message\":\"Sai\",\"details\":{\"student_id\":\"S1\"}}}");
        assertEquals("VALIDATION_ERROR", e.code);
        assertEquals("Sai", e.message);
        assertEquals("S1", e.details.get("student_id").getAsString());
    }

    @Test public void readsFlatAuthErrorResponse() {
        ApiError.Parsed e = ApiError.parse("{\"error\":\"INVALID_TOKEN\",\"message\":\"Het han\"}");
        assertEquals("INVALID_TOKEN", e.code);
        assertEquals("Het han", e.message);
        assertNull(e.details);
    }

    @Test public void unreadableBodiesGiveEmptyFields() {
        for (String body : new String[]{null, "", "<html>502</html>", "[]", "{\"error\":null}", "{}"}) {
            ApiError.Parsed e = ApiError.parse(body);
            assertEquals("", e.code);
            assertEquals("", e.message);
        }
    }

    @Test public void responseHelpersUseEitherShape() {
        Response<Object> flat = Response.error(401,
                ResponseBody.create(null, "{\"error\":\"MISSING_TOKEN\",\"message\":\"Thieu\"}"));
        assertEquals("MISSING_TOKEN", ApiError.code(flat));
        Response<Object> nested = Response.error(503,
                ResponseBody.create(null, "{\"error\":{\"code\":\"EMAIL_NOT_CONFIGURED\",\"message\":\"x\"}}"));
        assertEquals("EMAIL_NOT_CONFIGURED: x", ApiError.message(nested));
        assertEquals("HTTP 500", ApiError.message(Response.error(500, ResponseBody.create(null, "oops"))));
    }
}
