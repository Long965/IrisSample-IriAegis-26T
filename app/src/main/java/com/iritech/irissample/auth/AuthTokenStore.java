package com.iritech.irissample.auth;

import android.content.Context;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;

/** Token destination: persisted sessions or an uncommitted login attempt. */
public interface AuthTokenStore {
    String getAuthToken();
    String getRefreshToken();
    void setAuthToken(String token);
    void setRefreshToken(String token);
    void clearAuthSession();

    static AuthTokenStore persisted(Context context) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        return new AuthTokenStore() {
            public String getAuthToken() { return prefs.getAuthToken(); }
            public String getRefreshToken() { return prefs.getRefreshToken(); }
            public void setAuthToken(String token) { prefs.setAuthToken(token); }
            public void setRefreshToken(String token) { prefs.setRefreshToken(token); }
            public void clearAuthSession() { prefs.clearAuthSession(); }
        };
    }

    final class Memory implements AuthTokenStore {
        private volatile String access, refresh;
        public String getAuthToken() { return access; }
        public String getRefreshToken() { return refresh; }
        public void setAuthToken(String token) { access = token; }
        public void setRefreshToken(String token) { refresh = token; }
        public void clearAuthSession() { access = null; refresh = null; }
    }
}
