package com.iritech.irissample.sync.util;

import java.io.File;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;

/**
 * Utility helper chuyển đổi dữ liệu và File ảnh sang định dạng MultipartBody/RequestBody cho Retrofit
 */
public final class MultipartHelper {

    private MultipartHelper() { }

    /**
     * Chuyển file ảnh trên đĩa thành MultipartBody.Part để gửi qua HTTP Multipart Form
     */
    public static MultipartBody.Part prepareImagePart(String partName, File file) {
        if (file == null || !file.isFile()) return null;
        RequestBody requestFile = RequestBody.create(MediaType.parse("image/jpeg"), file);
        return MultipartBody.Part.createFormData(partName, file.getName(), requestFile);
    }

    /**
     * Chuyển chuỗi văn bản thành RequestBody plain-text
     */
    public static RequestBody createTextBody(String value) {
        if (value == null) return null;
        return RequestBody.create(MediaType.parse("text/plain"), value);
    }
}
