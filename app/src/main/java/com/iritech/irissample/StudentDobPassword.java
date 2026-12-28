package com.iritech.irissample;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.iritech.irissample.auth.TokenAuthenticator;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Generates an initial student login password from date of birth (ddMMyyyy),
 * provisions the student account via the existing backend API, and triggers
 * an activation email prompting the student to sign in and change their password.
 */
public final class StudentDobPassword {
    private static final String TAG = "StudentDobPassword";
    private static final Pattern DOB_PATTERN = Pattern.compile("^(\\d{1,2})[/-](\\d{1,2})[/-](\\d{4})$");

    private StudentDobPassword() {}

    /**
     * Converts a valid dd/MM/yyyy (or dd-MM-yyyy) date of birth into an 8-digit
     * password ddMMyyyy (e.g. "15/08/2004" -> "15082004"). Returns null if invalid.
     */
    public static String passwordFromDob(String rawDob) {
        if (rawDob == null) return null;
        String trimmed = rawDob.trim();
        Matcher m = DOB_PATTERN.matcher(trimmed);
        if (!m.matches()) return null;
        int day, month, year;
        try {
            day = Integer.parseInt(m.group(1));
            month = Integer.parseInt(m.group(2));
            year = Integer.parseInt(m.group(3));
        } catch (NumberFormatException invalid) {
            return null;
        }
        if (year < 1900 || year > 2100 || month < 1 || month > 12 || day < 1 || day > 31) {
            return null;
        }
        Calendar cal = Calendar.getInstance();
        cal.setLenient(false);
        cal.set(Calendar.YEAR, year);
        cal.set(Calendar.MONTH, month - 1);
        cal.set(Calendar.DAY_OF_MONTH, day);
        try {
            cal.getTime();
        } catch (IllegalArgumentException invalidDate) {
            return null;
        }
        return String.format(Locale.ROOT, "%02d%02d%04d", day, month, year);
    }

    public static boolean isValidDob(String rawDob) {
        return passwordFromDob(rawDob) != null;
    }

    static String activationEmailDetails(String studentId, String email, String tempPassword) {
        return "Bạn đã được tạo tài khoản IriAegis.\n"
                + "Mã sinh viên: " + studentId + "\n"
                + "Tài khoản đăng nhập (Email): " + email + "\n"
                + "Mật khẩu tạm (theo ngày sinh): " + tempPassword + "\n\n"
                + "Vui lòng đăng nhập ứng dụng IriAegis và đổi mật khẩu ngay trong lần đầu sử dụng.";
    }

    /**
     * Best-effort asynchronous account provisioning + activation email after a new student
     * is created in Server Mode by a Super Admin. Never blocks or rolls back the saved student profile.
     */
    public static void provisionAndEmail(Context context, String studentId, String fullName,
                                         String email, String dob) {
        if (context == null || studentId == null || studentId.trim().isEmpty()
                || email == null || email.trim().isEmpty()) {
            return;
        }
        String tempPassword = passwordFromDob(dob);
        if (tempPassword == null) return;

        Context app = context.getApplicationContext();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(app);
        if (!prefs.isServerMode() || prefs.getAuthToken() == null || prefs.getAuthToken().trim().isEmpty()) {
            return;
        }
        if (!AccessPolicy.can(DatabaseHelper.getInstance(app), AccessPolicy.Action.ADMIN_MANAGE, null)) {
            return;
        }
        ExistingStudentEnrollmentRepository owner = new ExistingStudentEnrollmentRepository(
                app, null, ExistingStudentEnrollmentRepository.identity(app));
        final String trimmedId = studentId.trim();
        final String trimmedEmail = email.trim();
        final String displayName = fullName == null || fullName.trim().isEmpty() ? trimmedId : fullName.trim();

        new Thread(() -> {
            try {
                if (!owner.sameIdentity()) return;
                String base = SyncApiFactory.normalizeAndValidateBaseUrl(prefs.getServerUrl());
                OkHttpClient client = new OkHttpClient.Builder()
                        .connectTimeout(15, TimeUnit.SECONDS)
                        .readTimeout(20, TimeUnit.SECONDS)
                        .followRedirects(false)
                        .followSslRedirects(false)
                        .authenticator(new TokenAuthenticator(app, base))
                        .addInterceptor(chain -> chain.proceed(chain.request().newBuilder()
                                .header("Authorization", "Bearer " + prefs.getAuthToken())
                                .header("Accept", "application/json")
                                .build()))
                        .build();
                StudentAccountApi api = new Retrofit.Builder()
                        .baseUrl(base)
                        .client(client)
                        .addConverterFactory(GsonConverterFactory.create())
                        .build()
                        .create(StudentAccountApi.class);
                Response<StudentAccountApi.Result> resp = api.provision(
                        trimmedId, new StudentAccountApi.Credentials(trimmedEmail, tempPassword)).execute();
                if (!owner.sameIdentity()) return;
                if (resp.isSuccessful()) {
                    EmailService.sendAccountNotification(app, "student_account_created",
                            trimmedEmail, displayName,
                            activationEmailDetails(trimmedId, trimmedEmail, tempPassword));
                } else if (resp.code() == 409) {
                    notifyUi(app, "Tài khoản hoặc email đã tồn tại. Không gửi lại mật khẩu.");
                } else {
                    Log.w(TAG, "Provision student account returned HTTP " + resp.code());
                    notifyUi(app, "Đã lưu sinh viên, nhưng chưa tự tạo được tài khoản (HTTP " + resp.code() + ").");
                }
            } catch (Exception e) {
                Log.w(TAG, "Auto-provision student account failed", e);
                notifyUi(app, "Đã lưu sinh viên, nhưng chưa kết nối được máy chủ để tạo tài khoản tự động.");
            }
        }, "student-dob-provision").start();
    }

    private static void notifyUi(Context app, String message) {
        new Handler(Looper.getMainLooper()).post(() ->
                AppNotice.makeText(app, message, Toast.LENGTH_LONG).show());
    }
}
