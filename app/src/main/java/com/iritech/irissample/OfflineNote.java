package com.iritech.irissample;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;

/** Câu thêm vào thông báo điểm danh khi lượt đó mới nằm trong máy. */
final class OfflineNote {
    private OfflineNote() { }

    static String of(Context context) {
        return text(new AndroidSyncPrefs(context).isServerMode(), online(context));
    }

    static String text(boolean serverMode, boolean online) {
        return !serverMode || online ? ""
                : "\n\nMất mạng: đã lưu trong máy, sẽ đồng bộ sau. Không cần điểm danh lại.";
    }

    private static boolean online(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) return false;
        Network active = manager.getActiveNetwork();
        NetworkCapabilities capabilities = active == null ? null : manager.getNetworkCapabilities(active);
        return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
}
