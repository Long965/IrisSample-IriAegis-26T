package com.iritech.irissample.sync.api;

import com.google.gson.JsonSyntaxException;
import com.iritech.irissample.network.ApiError;
import com.iritech.irissample.sync.data.ISyncPrefs;
import com.iritech.irissample.sync.model.SyncPullResponse;
import com.iritech.irissample.sync.model.SyncPushRequest;
import com.iritech.irissample.sync.model.SyncPushResponse;
import retrofit2.Response;

/**
 * Triển khai SyncApi thực tế sử dụng Retrofit (dành cho môi trường chạy thật)
 * Bọc các lỗi JsonSyntaxException và mã HTTP thành SyncApiException thống nhất.
 * Hỗ trợ nhận ISyncPrefs để tự động cập nhật Base URL / Token khi người dùng đổi trong Cài đặt.
 */
public class RetrofitSyncApi implements SyncApi {

    private final ISyncPrefs prefs;
    private SyncApiService service;

    public RetrofitSyncApi(SyncApiService service) {
        this.service = service;
        this.prefs = null;
    }

    public RetrofitSyncApi(ISyncPrefs prefs) {
        this.prefs = prefs;
        this.service = null;
    }

    private SyncApiService getService() {
        if (prefs != null) {
            return SyncApiFactory.createService(prefs);
        }
        return service;
    }

    @Override
    public SyncPushResponse push(SyncPushRequest request) throws Exception {
        try {
            boolean versioned=false;
            for(com.iritech.irissample.sync.model.SyncChange change:request.getChanges())if(change.getExpectedSeq()!=null)versioned=true;
            if(versioned){
                Response<com.google.gson.JsonObject> capabilities=getService().revisionCapabilities().execute();
                com.google.gson.JsonObject value=capabilities.body();
                if(!capabilities.isSuccessful()||value==null||!value.has("contract")||!"IRIAEGIS_SYNC_REVISION_V1".equals(value.get("contract").getAsString())||!value.has("enabled")||!value.get("enabled").getAsBoolean())
                    throw new SyncApiException(409,"Backend revision support required; pending edits preserved");
            }
            Response<SyncPushResponse> response = getService().pushChanges(request).execute();

            if (response.isSuccessful() && response.body() != null) {
                return response.body();
            }

            int code = response.code();
            throw new SyncApiException(code, ApiError.message(response));

        } catch (JsonSyntaxException e) {
            throw new SyncApiException(500, "Push failed: Malformed JSON syntax from server: " + e.getMessage());
        }
    }

    @Override
    public SyncPullResponse pull(long sinceSeq, int limit) throws Exception {
        try {
            Response<SyncPullResponse> response = getService().pullChanges(sinceSeq, limit).execute();

            if (response.isSuccessful() && response.body() != null) {
                return response.body();
            }

            int code = response.code();
            throw new SyncApiException(code, ApiError.message(response));

        } catch (JsonSyntaxException e) {
            throw new SyncApiException(500, "Pull failed: Malformed JSON syntax from server: " + e.getMessage());
        }
    }
}
