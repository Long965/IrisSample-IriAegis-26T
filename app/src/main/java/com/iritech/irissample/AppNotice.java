package com.iritech.irissample;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Drop-in replacement for {@code Toast.makeText}: same call shape, same Toast object (so it still
 * outlives a finishing Activity), but drawn as a rounded card with a status icon that follows the
 * light/dark theme. The kind (success/error/info) is inferred from the Vietnamese message text.
 */
final class AppNotice {
    enum Kind { SUCCESS, ERROR, INFO }

    private static final Pattern ERROR = Pattern.compile(
            "lỗi|thất bại|không thể|không được|không hợp lệ|không tìm thấy|không có quyền|từ chối|sai |sai$"
                    + "|chưa (tải|đọc|lưu|kết nối|xác thực|đăng nhập|được|có quyền|hợp lệ)|bị chặn|bị khóa|hết hạn"
                    + "|vui lòng|cần |trùng|quá |thiếu|error|failed|invalid|denied");
    private static final Pattern SUCCESS = Pattern.compile(
            "thành công|đã (lưu|xóa|thêm|cập nhật|tạo|gửi|xuất|nhập|sao chép|đặt|bật|tắt|khôi phục|sao lưu|đồng bộ|ghi|hoàn|đổi|gán|kết nối|điểm danh|đăng)"
                    + "|hoàn tất|xong");

    private static java.lang.ref.WeakReference<Toast> current;

    private AppNotice() { }

    static Toast makeText(Context context, CharSequence text, int duration) {
        return build(context, text, duration, classify(text));
    }

    static Toast makeText(Context context, int resId, int duration) {
        return makeText(context, context.getText(resId), duration);
    }

    static void show(Context context, CharSequence text, Kind kind) {
        build(context, text, Toast.LENGTH_SHORT, kind).show();
    }

    static Kind classify(CharSequence text) {
        if (text == null) return Kind.INFO;
        String value = text.toString().toLowerCase(new Locale("vi", "VN"));
        if (ERROR.matcher(value).find()) return Kind.ERROR;
        if (SUCCESS.matcher(value).find()) return Kind.SUCCESS;
        return Kind.INFO;
    }

    private static Toast build(Context context, CharSequence text, int duration, Kind kind) {
        // makeText keeps the text on the Toast for accessibility and tests; the custom view replaces only the look.
        Toast toast = Toast.makeText(context, text, duration);
        try {
            View view = LayoutInflater.from(context).inflate(R.layout.view_app_notice, null);
            ((TextView) view.findViewById(R.id.appNoticeText)).setText(text);
            ImageView icon = view.findViewById(R.id.appNoticeIcon);
            int color;
            switch (kind) {
                case SUCCESS: icon.setImageResource(R.drawable.ic_notice_success); color = 0xFF1E8E5A; break;
                case ERROR: icon.setImageResource(R.drawable.ic_notice_error); color = 0xFFD64550; break;
                default: icon.setImageResource(R.drawable.ic_notice_info); color = 0xFF0B766E; break;
            }
            icon.setBackgroundTintList(ColorStateList.valueOf(color));
            toast.setView(view);
            int offset = (int) (96 * context.getResources().getDisplayMetrics().density);
            toast.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, offset);
        } catch (RuntimeException fallback) {
            // A plain system toast is still better than losing the message.
        }
        // Keep only the newest notice on screen so rapid messages do not queue up.
        Toast previous = current == null ? null : current.get();
        if (previous != null) previous.cancel();
        current = new java.lang.ref.WeakReference<>(toast);
        return toast;
    }
}
