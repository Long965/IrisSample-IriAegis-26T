package com.iritech.irissample.sync.model;

import com.google.gson.Gson;
import com.iritech.irissample.sync.util.MultipartHelper;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServerModeContractTest {

    private final Gson gson = new Gson();

    @Test
    public void testCheckinFaceResponseSuccessDeserialization() {
        String json = "{\"matched\":true,\"student_id\":\"SV2026001\",\"student_name\":\"Nguyễn Văn A\",\"message\":\"Điểm danh thành công\"}";
        CheckinFaceResponse response = gson.fromJson(json, CheckinFaceResponse.class);

        assertNotNull(response);
        assertTrue(response.isMatched());
        assertEquals("SV2026001", response.getStudentId());
        assertEquals("Nguyễn Văn A", response.getStudentName());
        assertEquals("Điểm danh thành công", response.getMessage());
        assertNull(response.getErrorCode());
    }

    @Test
    public void testCheckinFaceResponseCreatedDeserialization() {
        String json = "{\"created\":true,\"status\":\"created\",\"checkin\":{\"student_id\":\"SV2026001\"},\"message\":\"Điểm danh thành công\"}";
        CheckinFaceResponse response = gson.fromJson(json, CheckinFaceResponse.class);

        assertNotNull(response);
        assertTrue(response.isMatched());
        assertEquals("SV2026001", response.getStudentId());
        assertEquals("Điểm danh thành công", response.getMessage());
        assertNull(response.getErrorCode());
    }

    @Test
    public void testCheckinFaceResponseErrorDeserialization() {
        String json = "{\"matched\":false,\"error\":{\"code\":\"INVALID_FACE_IMAGE\",\"message\":\"Khuôn mặt không khớp\"}}";
        CheckinFaceResponse response = gson.fromJson(json, CheckinFaceResponse.class);

        assertNotNull(response);
        assertFalse(response.isMatched());
        assertEquals("INVALID_FACE_IMAGE", response.getErrorCode());
        assertEquals("Khuôn mặt không khớp", response.getMessage());
    }

    @Test
    public void testMultipartHelperTextBody() throws Exception {
        RequestBody body = MultipartHelper.createTextBody("IT001");
        assertNotNull(body);
        assertEquals("text/plain; charset=utf-8", body.contentType().toString());
    }

    @Test
    public void testMultipartHelperNullFileReturnsNull() {
        MultipartBody.Part part = MultipartHelper.prepareImagePart("image", null);
        assertNull(part);
    }
}
