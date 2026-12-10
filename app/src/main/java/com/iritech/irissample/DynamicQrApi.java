package com.iritech.irissample;

import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.http.*;

/** Proposed endpoints, intentionally separate from staff face assertions. */
interface DynamicQrApi {
    @GET("api/v1/attendance/qr/capabilities") Call<DynamicQrProtocol.Capabilities> capabilities();
    @POST("api/v1/student/me/qr-check-ins/prepare") Call<DynamicQrProtocol.Exchange> prepare(@Body DynamicQrProtocol.PrepareRequest request);
    @Multipart @POST("api/v1/student/me/qr-check-ins") Call<DynamicQrProtocol.Receipt> submit(
            @Part("exchange_id") RequestBody exchange,@Part("client_event_id") RequestBody event,
            @Part("evidence_kind") RequestBody kind,@Part("context") RequestBody context,@Part MultipartBody.Part photo);
}
