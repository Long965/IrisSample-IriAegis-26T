package com.iritech.irissample;

import android.view.View;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.iritech.irissample.sync.worker.SyncWorkScheduler;

/** Kéo xuống để đọc lại danh sách; ở chế độ máy chủ thì đồng bộ luôn. */
final class PullRefresh {
    private static final long SPINNER_MS = 700;

    private PullRefresh() { }

    /** scroller là danh sách nằm bên trong; đang cuộn dở thì không kích hoạt làm mới. */
    static void attach(SwipeRefreshLayout layout, View scroller, Runnable reload) {
        layout.setColorSchemeResources(R.color.colorPrimaryDark);
        layout.setProgressBackgroundColorSchemeResource(R.color.colorCard);
        layout.setOnChildScrollUpCallback((parent, child) ->
                scroller.getVisibility() == View.VISIBLE && scroller.canScrollVertically(-1));
        layout.setOnRefreshListener(() -> {
            SyncWorkScheduler.triggerSyncIfServerMode(layout.getContext().getApplicationContext());
            reload.run();
            layout.postDelayed(() -> layout.setRefreshing(false), SPINNER_MS);
        });
    }
}
