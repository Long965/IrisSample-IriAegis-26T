package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.recyclerview.widget.RecyclerView;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

/** Giao diện "vòng mống mắt" của giảng viên: số liệu trên vòng, các nút cũ còn đủ, và ảnh chụp ba thẻ. Chỉ dùng dữ liệu giả. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IrisDesignRobolectricTest {
    private static final String SUPER = "iris.super@example.invalid", TEACHER = "iris.teacher@example.invalid",
            OTHER = "iris.other@example.invalid";
    private static final long DAY = TimeUnit.DAYS.toMillis(1);
    private Context context;
    private SQLiteDatabase db;
    private ActivityController<MainActivity> controller;
    private MainActivity activity;
    private TimeZone zone;
    private int nightMode;
    private long now;
    private String slotNow;

    @Before public void setUp() {
        zone = TimeZone.getDefault();
        nightMode = AppCompatDelegate.getDefaultNightMode();
        TimeZone.setDefault(SmartSchedulePlanner.ZONE); // ClassTime dùng giờ của máy, lịch dùng giờ Việt Nam
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("demo_data", 0).edit().putBoolean("seeded", true).commit(); // không tự tạo môn mẫu
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin(SUPER, "test-only-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(helper.insertAdmin(TEACHER, "test-only-password", "Trần Minh", "", "", "", null, "", "GV01"));
        assertTrue(helper.insertAdmin(OTHER, "test-only-password", "Other", "", "", "", null, "", "GV02"));

        now = System.currentTimeMillis();
        slotNow = slotAroundNow();
        String teacher = helper.getAdminIdByEmail(TEACHER), other = helper.getAdminIdByEmail(OTHER);
        subject(helper, "INT3120", "Lập trình thiết bị di động", slotNow, teacher);
        subject(helper, "INT2211", "Cơ sở dữ liệu", weekday(now + DAY) + " - 13:30 đến 15:30", teacher);
        subject(helper, "INT3105", "Kiến trúc phần mềm", weekday(now + 3 * DAY) + " - 07:30 đến 09:30", teacher);
        subject(helper, "OTHER", "Môn của người khác", slotNow, other);

        db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("UPDATE admin SET " + DatabaseHelper.COL_ADMIN_IS_FIRST_LOGIN + "=0"); // không hiện hộp thoại chào
            db.execSQL("UPDATE subjects SET " + DatabaseHelper.COL_SUBJECT_SEMESTER_START + "=?,"
                    + DatabaseHelper.COL_SUBJECT_SEMESTER_END + "=?", new Object[]{date(now - 90 * DAY), date(now + 60 * DAY)});
            for (int i = 1; i <= 41; i++) {
                ContentValues student = new ContentValues();
                student.put("student_id", id(i));
                student.put("full_name", "Sinh viên " + i);
                db.insertOrThrow("students", null, student);
                enroll(i, "INT3120");
                if (i <= 25) { enroll(i, "INT2211"); enroll(i, "INT3105"); }
            }
            enroll(1, "OTHER");
            checkin(1, "OTHER", now);
            // Hôm nay 32/40; bốn buổi trước mỗi buổi 36/40, trong đó có cả các bạn hôm nay chưa đến.
            for (int i = 1; i <= 32; i++) checkin(i, "INT3120", now);
            for (int week = 1; week <= 4; week++)
                for (int i = 5; i <= 40; i++) checkin(i, "INT3120", now - 7 * week * DAY);
            history("INT2211", now + DAY, 92);
            history("INT3105", now + 3 * DAY, 71);
            // Bạn thứ 41 có điểm danh hôm nay nhưng đã bị xóa.
            checkin(41, "INT3120", now);
            db.execSQL("UPDATE students SET deleted_at=? WHERE student_id=?", new Object[]{"2026-01-01T00:00:00Z", id(41)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        AccessPolicy.signIn(TEACHER);
    }

    @After public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        AppCompatDelegate.setDefaultNightMode(nightMode);
        TimeZone.setDefault(zone);
    }

    @Test public void attendanceCountsOnlyTodayAndStudentsStillEnrolled() {
        SmartScheduleRepository repository = new SmartScheduleRepository(context,
                ExistingStudentEnrollmentRepository.identity(context));
        assertArrayEquals(new int[]{32, 40}, repository.attendance(occurrence("INT3120", now)));
        assertArrayEquals(new int[]{36, 40}, repository.attendance(occurrence("INT3120", now - 7 * DAY)));
        assertArrayEquals(new int[]{0, 40}, repository.attendance(occurrence("INT3120", now - DAY)));
        assertNull("another teacher's course", repository.attendance(occurrence("OTHER", now)));
    }

    @Test public void presentPercentComesFromEverySession() {
        assertEquals(88, AttendanceSummaryText.info(context, "INT3120").present); // (4 × 36 + 32) / 200
        assertEquals(92, AttendanceSummaryText.info(context, "INT2211").present);
        assertEquals(71, AttendanceSummaryText.info(context, "INT3105").present);
        assertEquals(-1, AttendanceSummaryText.info(context, "OTHER").present);
        db.delete("checkin_history", "subject_id=?", new String[]{"INT3105"});
        assertEquals("no session yet", -1, AttendanceSummaryText.info(context, "INT3105").present);
    }

    @Test public void homeRingShowsTodaysCheckinsOfTheClassInProgress() throws Exception {
        open(false);
        assertEquals("Lập trình thiết bị di động", text(R.id.homeClass));
        assertEquals(activity.getString(R.string.home_now), text(R.id.homePhase));
        assertEquals(activity.getString(R.string.home_attend), text(R.id.homeAction));
        CharSequence spoken = activity.findViewById(R.id.homeRing).getContentDescription();
        assertEquals("32 " + activity.getString(R.string.ring_of_students, 40), String.valueOf(spoken));
    }

    @Test public void meTabKeepsEveryRow() throws Exception {
        open(false);
        activity.findViewById(R.id.navMe).performClick();
        View me = activity.findViewById(R.id.tabMe);
        assertNull(me.findViewById(R.id.switchSpeakName));
        assertEquals(me.findViewById(R.id.openFaceReview).getVisibility(), me.findViewById(R.id.meAttendanceTitle).getVisibility());
        android.widget.LinearLayout schedule = new android.widget.LinearLayout(activity);
        activity.getLayoutInflater().inflate(R.layout.view_schedule_reminders, schedule, true);
        assertNotNull(schedule.findViewById(R.id.switchSpeakName));
        assertEquals(View.VISIBLE, me.getVisibility());
        for (int id : new int[]{R.id.openProfile, R.id.openGuide, R.id.openSchedule,
                R.id.openSyncCenter, R.id.openBackup, R.id.openServer, R.id.switchDarkMode,
                R.id.openLogout, R.id.cardMockCheckin, R.id.btnDemoData, R.id.tv_version})
            assertNotNull("Missing " + name(id), me.findViewById(id));
        assertEquals("Trần Minh", text(R.id.personName));
        assertEquals("TM", String.valueOf(activity.findViewById(R.id.personRing).getContentDescription()));
    }

    @Test public void courseCardsKeepTheirButtonsAndShowPresence() throws Exception {
        open(false);
        activity.findViewById(R.id.navCourses).performClick();
        settle();
        layout();
        RecyclerView list = activity.findViewById(R.id.recyclerSubjects);
        assertEquals(3, list.getAdapter().getItemCount());
        // Tự tạo từng thẻ để không phụ thuộc thẻ nào đang nằm trong màn hình.
        int found = 0;
        for (int i = 0; i < 3; i++) {
            RecyclerView.ViewHolder holder = list.getAdapter().createViewHolder(list, list.getAdapter().getItemViewType(i));
            bind(list.getAdapter(), holder, i);
            View card = holder.itemView;
            for (int id : new int[]{R.id.btnMoreOptions, R.id.btnCheckinNow, R.id.btnViewStudents,
                    R.id.subjectDetailLegacyReports, R.id.btnImportStudents}) {
                View button = card.findViewById(id);
                assertNotNull("Missing " + name(id), button);
                assertTrue(name(id) + " does nothing", button.hasOnClickListeners());
            }
            String subject = card.<TextView>findViewById(R.id.txtSubjectId).getText().toString();
            String percent = subject.equals("INT3120") ? "88%" : subject.equals("INT2211") ? "92%" : "71%";
            assertEquals(subject, percent + " có mặt",
                    String.valueOf(card.findViewById(R.id.subjectRing).getContentDescription()));
            assertEquals(activity.getColor(CourseTone.forSubject(subject).ink),
                    card.<TextView>findViewById(R.id.txtSubjectName).getCurrentTextColor());
            TextView label = card.findViewById(R.id.subjectRingLabel);
            assertEquals(activity.getString(R.string.ring_present), label.getText().toString());
            assertEquals(View.VISIBLE, label.getVisibility());
            if (subject.equals("INT3120")) {
                found++;
                assertEquals(View.VISIBLE, card.findViewById(R.id.btnCheckinNow).getVisibility());
            }
        }
        assertEquals(1, found);
    }

    @Test public void courseTonesKeepTextAndWarningsReadableDayAndNight() {
        for (int mode : new int[]{Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES}) {
            Configuration config = new Configuration(context.getResources().getConfiguration());
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | mode;
            Context themed = context.createConfigurationContext(config);
            for (String subject : new String[]{"C1", "C2", "C3", "C4"}) {
                CourseTone tone = CourseTone.forSubject(subject);
                assertEquals(Math.floorMod(subject.hashCode(), 4), tone.ordinal());
                int background = themed.getColor(tone.background);
                for (int id : new int[]{tone.ink, R.color.colorDangerText})
                    assertTrue(tone + " " + mode, androidx.core.graphics.ColorUtils.calculateContrast(
                            themed.getColor(id), background) >= 4.5);
            }
        }
    }

    @Test public void initialsUseTheFirstAndLastWord() {
        assertEquals("", IrisRing.initials(null));
        assertEquals("", IrisRing.initials("   "));
        assertEquals("M", IrisRing.initials("minh"));
        assertEquals("TM", IrisRing.initials("Trần Minh"));
        assertEquals("ĐA", IrisRing.initials("  đỗ  văn   an "));
    }

    @Test public void rendersLight() throws Exception { render(false); }
    @Test public void rendersNight() throws Exception { render(true); }

    @Test public void innerScreensLight() throws Exception { inner(false); }
    @Test public void innerScreensNight() throws Exception { inner(true); }

    /** Mọi màn bên trong với dữ liệu thật như lúc dùng; ảnh cao 1500dp để thấy cả phần phải cuộn. */
    private void inner(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w360dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        IrisApplication.setDarkModeEnabled(context, night);
        String folder = night ? "toi" : "sang";
        java.util.List<String> problems = new java.util.ArrayList<>();
        shot(folder, "01-danh-sach-sv-mon", screen(StudentListActivity.class).putExtra("subject_id", "INT3120"), problems);
        shot(folder, "02-danh-sach-sv-chung", screen(StudentListActivity.class), problems);
        shot(folder, "03-ho-so-sv", screen(StudentDetailActivity.class).putExtra("student_id", id(3)), problems);
        shot(folder, "04-them-sv", screen(AddStudentActivity.class).putExtra("subject_id", "INT3120"), problems);
        shot(folder, "05-them-mon", screen(AddSubjectActivity.class), problems);
        shot(folder, "06-quan-ly-diem-danh", screen(AttendanceManagementActivity.class).putExtra("subject_id", "INT3120"), problems);
        shot(folder, "07-canh-bao-vang", screen(AttendanceWarningActivity.class).putExtra("subject_id", "INT3120"), problems);
        shot(folder, "08-lich-day", SmartScheduleActivity.intent(context), problems);
        shot(folder, "09-dong-bo", SyncCenterActivity.intent(context), problems);
        shot(folder, "10-ho-so-toi", screen(ProfileActivity.class), problems);
        shot(folder, "11-cau-hinh-may-chu", screen(ServerSettingsActivity.class), problems);
        shot(folder, "12-kiem-tra-dot-xuat", SpotCheckActivity.intent(context, "INT3120"), problems);
        shot(folder, "13-nhap-csv-sv", screen(ImportCsvActivity.class).putExtra("subject_id", "INT3120"), problems);
        shot(folder, "14-nhap-csv-mon", screen(SubjectCsvImportActivity.class), problems);
        shot(folder, "15-mau-csv", screen(CsvTemplateActivity.class).putExtra("subject_id", "INT3120"), problems);
        AccessPolicy.signIn(SUPER);
        shot(folder, "20-ds-giang-vien", screen(AdminListActivity.class).putExtra("USER_EMAIL", SUPER), problems);
        shot(folder, "21-ct-giang-vien", screen(AdminDetailActivity.class).putExtra("SUPER_ADMIN_EMAIL", SUPER)
                .putExtra("TARGET_ADMIN_EMAIL", TEACHER), problems);
        shot(folder, "22-them-giang-vien", screen(RegisterAdminActivity.class).putExtra("SUPER_ADMIN_EMAIL", SUPER), problems);
        shot(folder, "23-sao-luu", screen(BackupRestoreActivity.class).putExtra("USER_EMAIL", SUPER), problems);
        shot(folder, "24-nhat-ky", screen(LocalAuditActivity.class), problems);
        shot(folder, "25-nhap-csv-gv", screen(TeacherCsvImportActivity.class), problems);
        AccessPolicy.signOut();
        shot(folder, "30-dang-nhap", screen(LoginActivity.class), problems);
        shot(folder, "31-quen-mat-khau", screen(ForgotPasswordActivity.class), problems);
        File report = new File("../artifacts/phase1/huong-a/loi-" + folder + ".txt");
        try (java.io.Writer out = new java.io.OutputStreamWriter(new FileOutputStream(report), "UTF-8")) {
            for (String line : problems) out.write(line + "\n");
        }
    }

    private Intent screen(Class<?> type) { return new Intent(context, type).putExtra("USER_EMAIL", TEACHER); }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void shot(String folder, String name, Intent intent, java.util.List<String> problems) {
        ActivityController<? extends android.app.Activity> opened = null;
        try {
            opened = (ActivityController) Robolectric.buildActivity(
                    (Class) Class.forName(intent.getComponent().getClassName()), intent).setup();
            android.app.Activity target = opened.get();
            for (int i = 0; i < 60; i++) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10); }
            settle();
            if (target.isFinishing()) { problems.add(name + ": màn tự đóng"); return; }
            capture(folder, name, target, problems);
            com.google.android.material.tabs.TabLayout tabs = tabs(target.findViewById(android.R.id.content));
            for (int i = 1; tabs != null && i < tabs.getTabCount(); i++) {
                tabs.getTabAt(i).select();
                for (int k = 0; k < 40; k++) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10); }
                capture(folder, name + "-the" + (i + 1), target, problems);
            }
        } catch (Throwable broken) {
            problems.add(name + ": KHÔNG MỞ ĐƯỢC " + broken);
        } finally {
            try { if (opened != null) opened.pause().stop().destroy(); } catch (Throwable ignored) { }
        }
    }

    private static com.google.android.material.tabs.TabLayout tabs(View view) {
        if (view instanceof com.google.android.material.tabs.TabLayout)
            return view.isShown() ? (com.google.android.material.tabs.TabLayout) view : null;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            com.google.android.material.tabs.TabLayout found = tabs(((ViewGroup) view).getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private void capture(String folderName, String name, android.app.Activity target, java.util.List<String> problems) throws Exception {
        float density = target.getResources().getDisplayMetrics().density;
        int width = Math.round(360 * density), height = Math.round(1500 * density);
        ViewGroup frame = target.findViewById(android.R.id.content);
        View screen = frame.getChildAt(0);
        for (int pass = 0; pass < 2; pass++) {
            screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            screen.layout(0, 0, width, height);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        File folder = new File("../artifacts/phase1/huong-a/ben-trong-" + folderName);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(androidx.core.content.ContextCompat.getColor(target, R.color.home_bg));
        screen.draw(canvas);
        try (FileOutputStream stream = new FileOutputStream(new File(folder, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        bitmap.recycle();
        inspect(name, screen, problems);
    }

    /** Nút xuống dòng, chữ bị cắt hoặc bị rút gọn bằng dấu ba chấm. */
    private static void inspect(String name, View view, java.util.List<String> problems) {
        if (view.getVisibility() != View.VISIBLE || view.getWidth() == 0) return;
        if (view instanceof TextView && ((TextView) view).getLayout() != null && ((TextView) view).length() > 0) {
            TextView text = (TextView) view;
            android.text.Layout lines = text.getLayout();
            String id = view.getId() <= 0 ? view.getClass().getSimpleName() : resource(view);
            String where = name + " / " + id + " / \"" + text.getText().toString().replace('\n', ' ') + "\"";
            if (text instanceof android.widget.Button && lines.getLineCount() > 1) problems.add(where + ": nút xuống " + lines.getLineCount() + " dòng");
            if (lines.getHeight() + text.getCompoundPaddingTop() + text.getCompoundPaddingBottom() > text.getHeight() + 2)
                problems.add(where + ": chữ bị cắt theo chiều cao");
            for (int i = 0; i < lines.getLineCount(); i++)
                if (lines.getEllipsisCount(i) > 0) { problems.add(where + ": bị rút gọn bằng dấu ba chấm"); break; }
        }
        if (view instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) inspect(name, ((ViewGroup) view).getChildAt(i), problems);
    }
    private static String resource(View view) {
        try { return view.getResources().getResourceEntryName(view.getId()); } catch (RuntimeException generated) { return "?"; }
    }

    private void render(boolean night) throws Exception {
        open(night);
        String folder = night ? "toi" : "sang";
        save(folder, "gv-trang-chu");
        activity.findViewById(R.id.navCourses).performClick();
        save(folder, "gv-mon-hoc");
        activity.findViewById(R.id.navMe).performClick();
        save(folder, "gv-toi");
    }

    private void open(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w360dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        IrisApplication.setDarkModeEnabled(context, night);
        controller = Robolectric.buildActivity(MainActivity.class, new Intent(context, MainActivity.class)
                .putExtra("USER_EMAIL", TEACHER).putExtra("USER_NAME", "Trần Minh")).setup();
        activity = controller.get();
        // Lịch và số liệu tổng quan được đọc ở luồng khác.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        String pending = activity.getString(R.string.home_pending);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse("Screen closed itself", activity.isFinishing());
            if (activity.findViewById(R.id.homeClass) != null && !pending.equals(text(R.id.homeCourses))) {
                settle();
                return;
            }
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        fail("Home did not finish loading");
    }

    /** Chạy nốt hiệu ứng chuyển thẻ; ngắn hơn chu kỳ 30 giây của bảng lịch. */
    private static void settle() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); }

    private View layout() {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(360 * density), height = Math.round(800 * density);
        View screen = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        screen.layout(0, 0, width, height);
        return screen;
    }

    private void save(String folderName, String name) throws Exception {
        settle();
        View screen = layout();
        File folder = new File("../artifacts/phase1/huong-a/" + folderName);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(screen.getWidth(), screen.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(androidx.core.content.ContextCompat.getColor(activity, R.color.home_bg));
        screen.draw(canvas);
        try (FileOutputStream stream = new FileOutputStream(new File(folder, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        bitmap.recycle();
    }

    @SuppressWarnings("unchecked")
    private static void bind(RecyclerView.Adapter<?> adapter, RecyclerView.ViewHolder holder, int position) {
        ((RecyclerView.Adapter<RecyclerView.ViewHolder>) adapter).bindViewHolder(holder, position);
    }
    private String text(int id) { return activity.<TextView>findViewById(id).getText().toString(); }
    private String name(int id) { return activity.getResources().getResourceEntryName(id); }

    private static Calendar vietnam(long time) {
        Calendar calendar = Calendar.getInstance(SmartSchedulePlanner.ZONE, Locale.ROOT);
        calendar.setTimeInMillis(time);
        return calendar;
    }
    private static String weekday(long time) {
        int day = vietnam(time).get(Calendar.DAY_OF_WEEK);
        return day == Calendar.SUNDAY ? "Chủ nhật" : "Thứ " + day;
    }
    /** Từ một giờ trước đến một giờ sau; đầu ngày thì bắt đầu lúc 00:00, cuối ngày thì là ca qua đêm. */
    private String slotAroundNow() {
        Calendar calendar = vietnam(now);
        int minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE);
        int start = Math.max(0, minute - 60), end = (minute + 60) % 1440;
        return String.format(Locale.ROOT, "%s - %02d:%02d đến %02d:%02d", weekday(now),
                start / 60, start % 60, end / 60, end % 60);
    }
    private static String date(long time) {
        SimpleDateFormat format = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        format.setTimeZone(SmartSchedulePlanner.ZONE);
        return format.format(new Date(time));
    }
    private SmartSchedulePlanner.Occurrence occurrence(String subject, long start) {
        return new SmartSchedulePlanner.Occurrence(new SmartSchedulePlanner.Course(subject, subject, slotNow, null, null),
                start, start + 60 * SmartSchedulePlanner.MINUTE);
    }

    private static String id(int number) { return String.format(Locale.ROOT, "SV%03d", number); }
    private static void subject(DatabaseHelper helper, String id, String name, String slot, String teacher) {
        assertTrue("Bad slot " + slot, AttendanceTimeUtils.isValidTimeSlot(slot));
        assertTrue(helper.createSubject(id, name, slot, teacher, teacher) != -1);
    }
    private void enroll(int student, String subject) {
        ContentValues values = new ContentValues();
        values.put("student_id", id(student));
        values.put("subject_id", subject);
        values.put("enrollment_status", "Enrolled");
        db.insertOrThrow("enrollments", null, values);
    }
    private void checkin(int student, String subject, long time) {
        ContentValues values = new ContentValues();
        values.put("student_id", id(student));
        values.put("subject_id", subject);
        values.put("checkin_date", date(time));
        values.put("checkin_time", "07:00:00");
        db.insertOrThrow("checkin_history", null, values);
    }
    /** 25 sinh viên × 4 buổi trước = 100 lượt; đúng present lượt có mặt, lượt vắng rải đều. */
    private void history(String subject, long next, int present) {
        for (int k = 0; k < 100; k++)
            if ((k + 1) * present / 100 > k * present / 100)
                checkin(k % 25 + 1, subject, next - 7 * (k / 25 + 1) * DAY);
    }
}
