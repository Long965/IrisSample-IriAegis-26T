package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A read-only walkthrough. The illustrations never use student records or camera frames. */
public final class RoleGuide {
    private static final String[][] OVERVIEW_TIPS = {
            {"Chào mừng đến với IriAegis",
                    "Ứng dụng hỗ trợ điểm danh bằng khuôn mặt và mã QR cho 3 vai trò: Quản trị viên (Super Admin), Giảng viên và Sinh viên."},
            {"Chế độ Máy chủ & Ngoại tuyến",
                    "Nhấn “Cấu hình máy chủ” để kết nối đồng bộ lớp học, điểm danh QR và duyệt khuôn mặt. Khi chưa kết nối, app dùng dữ liệu cục bộ trên máy."},
            {"Hướng dẫn chi tiết sau đăng nhập",
                    "Sau khi đăng nhập, mở Tôi → Hệ thống → Hướng dẫn sử dụng để xem từng bước chi tiết theo đúng vai trò của bạn."}
    };

    private RoleGuide() {}

    /** Compact teal overview tips dialog shown from the Login screen (inspired by onboarding tips). */
    public static void showOverview(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        int pad = FeatureUi.dp(activity, 20);
        int bgColor = activity.getColor(R.color.home_accent);
        int fgColor = activity.getColor(R.color.iris_on_ink);

        android.graphics.drawable.GradientDrawable cardBg = new android.graphics.drawable.GradientDrawable();
        cardBg.setColor(bgColor);
        cardBg.setCornerRadius(FeatureUi.dp(activity, 18));

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg);
        card.setPadding(pad, FeatureUi.dp(activity, 16), pad, FeatureUi.dp(activity, 16));

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(activity);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(fgColor);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView close = new TextView(activity);
        close.setText("×");
        close.setTextSize(24f);
        close.setTextColor(fgColor);
        close.setGravity(Gravity.CENTER);
        close.setMinimumWidth(FeatureUi.dp(activity, 48));
        close.setMinimumHeight(FeatureUi.dp(activity, 48));
        close.setContentDescription("Đóng hướng dẫn");
        header.addView(close);
        card.addView(header);

        TextView body = new TextView(activity);
        body.setTextSize(15f);
        body.setTextColor(fgColor);
        body.setLineSpacing(0f, 1.25f);
        body.setPadding(0, FeatureUi.dp(activity, 8), 0, FeatureUi.dp(activity, 18));
        card.addView(body);

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);

        TextView prev = new TextView(activity);
        prev.setText("Trước");
        prev.setTextSize(14f);
        prev.setTypeface(Typeface.DEFAULT_BOLD);
        prev.setTextColor(fgColor);
        prev.setGravity(Gravity.CENTER);
        prev.setMinimumWidth(FeatureUi.dp(activity, 48));
        prev.setMinimumHeight(FeatureUi.dp(activity, 48));
        footer.addView(prev);

        TextView dots = new TextView(activity);
        dots.setTextSize(16f);
        dots.setTextColor(fgColor);
        dots.setGravity(Gravity.CENTER);
        footer.addView(dots, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView next = new TextView(activity);
        next.setText("Tiếp");
        next.setTextSize(14f);
        next.setTypeface(Typeface.DEFAULT_BOLD);
        next.setTextColor(fgColor);
        next.setGravity(Gravity.CENTER);
        next.setMinimumWidth(FeatureUi.dp(activity, 48));
        next.setMinimumHeight(FeatureUi.dp(activity, 48));
        footer.addView(next);
        card.addView(footer);

        AlertDialog dialog = new AlertDialog.Builder(activity).setView(card).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        final int[] page = {0};
        Runnable render = () -> {
            int p = page[0];
            title.setText(OVERVIEW_TIPS[p][0]);
            body.setText(OVERVIEW_TIPS[p][1]);
            StringBuilder dotStr = new StringBuilder();
            for (int i = 0; i < OVERVIEW_TIPS.length; i++) {
                if (i > 0) dotStr.append("  ");
                dotStr.append(i == p ? "●" : "○");
            }
            dots.setText(dotStr.toString());
            prev.setVisibility(p == 0 ? View.INVISIBLE : View.VISIBLE);
            next.setText(p == OVERVIEW_TIPS.length - 1 ? "Xong" : "Tiếp");
        };
        render.run();

        close.setOnClickListener(v -> dialog.dismiss());
        prev.setOnClickListener(v -> {
            if (page[0] > 0) {
                page[0]--;
                render.run();
            }
        });
        next.setOnClickListener(v -> {
            if (page[0] < OVERVIEW_TIPS.length - 1) {
                page[0]++;
                render.run();
            } else {
                dialog.dismiss();
            }
        });
        dialog.show();
    }

    public static void show(Activity activity, String role) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        boolean student = "STUDENT".equals(role);
        boolean manager = "SUPER_ADMIN".equals(role);
        if (!student && !manager && !"ADMIN".equals(role)) return;

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = FeatureUi.dp(activity, 18);
        body.setPadding(pad, 0, pad, pad);
        scroll.addView(body);
        RoleGuideContent guide = new RoleGuideContent(body);
        if (student) {
            guide.section("Điểm danh bằng mã QR");
            guide.step(Scene.PROFILE, "Đăng ký khuôn mặt",
                    "Mở Tôi → " + StudentFaceModel.TITLE + ". Nếu chưa đăng ký hoặc cần cập nhật, hãy chụp ảnh và chờ giảng viên duyệt.");
            guide.step(Scene.QR, QrScanActivity.TITLE,
                    "Trên Trang chủ, chọn “" + QrScanActivity.TITLE + "”. Cho phép dùng camera rồi đưa mã của giảng viên vào khung.");
            guide.step(Scene.FACE, "Xác minh khuôn mặt",
                    "Kiểm tra tên môn, bấm “Xác minh khuôn mặt” và làm theo hướng dẫn. Chờ thông báo thành công. Nếu mã hết hạn, chọn “Quét lại”.");
            guide.section("Tra cứu và tài khoản");
            guide.step(Scene.LIST, activity.getString(R.string.row_history),
                    "Mở Môn học, tìm môn và chọn “Lịch sử điểm danh”. Để xem tất cả các môn, mở Tôi → Lịch sử điểm danh.");
            guide.step(Scene.PROFILE, activity.getString(R.string.student_self_change_password),
                    "Trong Tôi, chọn “Đổi mật khẩu”. Nhập mật khẩu hiện tại, nhập lại mật khẩu mới để xác nhận, rồi đăng nhập lại sau khi lưu.");
        } else {
            if (manager) {
                guide.section("Quản lý hệ thống");
                guide.step(Scene.LIST, "Trang chủ",
                        "Chọn Quản lý giảng viên, Quản lý sinh viên hoặc Quản lý môn học để mở đúng danh sách.");
                guide.step(Scene.MENU, ClassAccountsActivity.TITLE,
                        "Ở chế độ máy chủ, mở Môn học → Sinh viên → ⋮ → Tạo tài khoản cho lớp. Kiểm tra số lượng rồi xác nhận. Chọn “Lưu danh sách” để giữ mật khẩu tạm ở nơi an toàn.");
                guide.step(Scene.PROFILE, activity.getString(R.string.student_account_title),
                        "Mở hồ sơ sinh viên trên máy chủ, chọn “Quản lý tài khoản sinh viên” rồi chọn “Khóa tài khoản” hoặc “Mở khóa tài khoản”.");
            }
            guide.section("Điểm danh theo môn");
            guide.step(Scene.LIST, "Mở danh sách lớp",
                    "Vào Môn học, tìm môn cần dạy rồi bấm “Sinh viên” trên thẻ môn.");
            guide.step(Scene.FACE, "Điểm danh",
                    "Trên máy chủ, bấm “Điểm danh” và đưa một khuôn mặt vào khung. Nếu dùng dữ liệu trên máy, chọn sinh viên trước và nhập mật khẩu điểm danh khi được hỏi.");
            guide.step(Scene.QR, "Mở mã QR điểm danh",
                    "Ở chế độ máy chủ, bấm “Mở mã QR điểm danh” trong danh sách lớp. Cho sinh viên quét mã, kiểm tra số lượt đã ghi nhận và bấm “Kết thúc”.");
            guide.step(Scene.MENU, "Duyệt khuôn mặt",
                    "Trong danh sách lớp trên máy chủ, bấm ⋮ → Duyệt khuôn mặt. Đối chiếu ảnh, đánh dấu yêu cầu rồi chọn “Duyệt” hoặc “Từ chối”.");
            guide.section("Theo dõi buổi học");
            guide.step(Scene.LIST, "Lịch sử", "Trong Môn học, chọn “Lịch sử” trên thẻ môn để kiểm tra các buổi điểm danh.");
            guide.step(Scene.CLOCK, "Nhắc lịch dạy",
                    "Mở Tôi → Xem lịch dạy → Thời gian nhắc. Chọn số phút, bật “Nhắc lịch dạy” và cho phép thông báo.");
        }
        String name = student ? "Sinh viên" : manager ? "Super Admin" : "Giảng viên";
        new AlertDialog.Builder(activity).setTitle("Hướng dẫn · " + name)
                .setView(scroll).setPositiveButton("Đóng", null).show();
    }

    private static final class RoleGuideContent {
        final LinearLayout body;
        final Context context;
        int index;

        RoleGuideContent(LinearLayout body) {
            this.body = body;
            context = body.getContext();
        }

        TextView label(LinearLayout parent, String text, int size, int color, boolean bold) {
            TextView view = new TextView(context);
            view.setText(text);
            view.setTextSize(size);
            view.setTextColor(context.getColor(color));
            if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
            parent.addView(view);
            return view;
        }

        void section(String title) {
            index = 0;
            TextView heading = label(body, title, 18, R.color.home_accent, true);
            heading.setPadding(0, FeatureUi.dp(context, 18), 0, FeatureUi.dp(context, 6));
        }

        void step(Scene scene, String title, String text) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.TOP);
            int gap = FeatureUi.dp(context, 10);
            row.setPadding(0, gap, 0, gap);
            body.addView(row);
            row.addView(new Preview(context, scene), FeatureUi.dp(context, 68), FeatureUi.dp(context, 86));
            LinearLayout copy = new LinearLayout(context);
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setPadding(gap, 0, 0, 0);
            row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            label(copy, ++index + ". " + title, 16, R.color.home_ink, true);
            TextView detail = label(copy, text, 14, R.color.home_muted, false);
            detail.setPadding(0, gap / 2, 0, 0);
            detail.setLineSpacing(0, 1.1f);
        }
    }

    private enum Scene { PROFILE, LIST, MENU, FACE, QR, CLOCK }

    /** Miniature phone screens. No scannable codes or interactive controls. */
    private static final class Preview extends View {
        private final Scene scene;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final int TEAL = 0xff006c67, MINT = 0xffc2ebe3, PAPER = 0xffffffff;
        private static final int GOLD = 0xffffb652, SLATE = 0xff24474e;

        Preview(Context context, Scene scene) {
            super(context);
            this.scene = scene;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        private void box(Canvas c, float l, float t, float r, float b, float radius, int color) {
            ink.setColor(color);
            c.drawRoundRect(l, t, r, b, radius, radius, ink);
        }

        private void dot(Canvas c, int x, int y, int r, int color) {
            ink.setColor(color);
            c.drawCircle(x, y, r, ink);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            c.scale(getWidth() / 68f, getHeight() / 86f);
            box(c, 0, 4, 68, 82, 14, MINT);
            box(c, 9, 0, 59, 86, 9, SLATE);
            box(c, 11, 2, 57, 84, 7, PAPER);
            box(c, 27, 4, 41, 6, 1, SLATE);
            box(c, 15, 11, 37, 15, 2, TEAL);
            for (int i = 0; i < 3; i++) dot(c, 51, 10 + i * 3, 1, SLATE);
            box(c, 15, 20, 53, 60, 5, MINT);
            box(c, 15, 65, 53, 75, 5, TEAL);
            box(c, 25, 69, 43, 71, 1, PAPER);
            box(c, 27, 79, 41, 81, 1, SLATE);
            switch (scene) {
                case QR:
                    box(c, 19, 25, 49, 55, 1, PAPER);
                    for (int i = 0; i < 3; i++) {
                        int x = i == 1 ? 37 : 21, y = i == 2 ? 43 : 27;
                        box(c, x, y, x + 10, y + 10, 1, SLATE);
                        box(c, x + 3, y + 3, x + 7, y + 7, 0, PAPER);
                    }
                    box(c, 36, 44, 40, 48, 0, SLATE);
                    box(c, 43, 48, 47, 52, 0, SLATE);
                    box(c, 13, 39, 55, 41, 1, TEAL);
                    break;
                case CLOCK:
                    dot(c, 34, 39, 16, TEAL);
                    dot(c, 34, 39, 13, PAPER);
                    box(c, 33, 29, 35, 40, 1, TEAL);
                    box(c, 33, 38, 43, 40, 1, TEAL);
                    dot(c, 34, 39, 2, GOLD);
                    break;
                case PROFILE:
                case FACE:
                    dot(c, 34, 35, 8, TEAL);
                    box(c, 22, 45, 46, 55, 5, TEAL);
                    if (scene == Scene.FACE) {
                        box(c, 16, 37, 52, 39, 1, GOLD);
                        dot(c, 46, 50, 6, PAPER);
                        dot(c, 46, 50, 4, TEAL);
                    }
                    break;
                case LIST:
                case MENU:
                    for (int i = 0; i < 3; i++) {
                        int y = 27 + 13 * i;
                        box(c, 17, y - 5, 51, y + 5, 3, i == 1 ? TEAL : PAPER);
                        dot(c, 23, y, 3, i == 1 ? GOLD : MINT);
                        box(c, 29, y - 1, 46, y + 1, 1, i == 1 ? PAPER : TEAL);
                    }
                    if (scene == Scene.MENU) {
                        box(c, 29, 18, 56, 46, 3, SLATE);
                        for (int i = 0; i < 3; i++) box(c, 33, 22 + i * 8, 52, 25 + i * 8, 1, i == 1 ? GOLD : PAPER);
                    }
                    break;
            }
            int y = scene == Scene.MENU ? 13 : scene == Scene.LIST ? 40 : 70;
            dot(c, 51, y, 7, 0x70ffb652);
            dot(c, 51, y, 4, GOLD);
            dot(c, 51, y, 2, PAPER);
        }
    }
}
