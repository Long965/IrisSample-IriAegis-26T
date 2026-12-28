package com.iritech.irissample;

import android.os.AsyncTask;
import android.util.Log;
import android.content.Context;
import android.util.Base64;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import retrofit2.Response;

import java.util.Properties;
import javax.mail.Authenticator; 
import javax.mail.Message; // này dùng để tạo email message
import javax.mail.MessagingException; // này dùng để xử lý lỗi liên quan đến email
import javax.mail.PasswordAuthentication; // này dùng để xác thực email
import javax.mail.Session; // này dùng để tạo phiên làm việc với máy chủ email
import javax.mail.Transport; // này dùng để gửi email
import javax.mail.internet.InternetAddress; // này dùng để định dạng địa chỉ email
import javax.mail.internet.MimeMessage; // này dùng để tạo email theo định dạng MIME
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMultipart;
import javax.mail.Multipart;
import javax.activation.DataHandler;
import javax.activation.FileDataSource;
import java.io.File;


// Account and report emails are sent through the authenticated backend API.
// SMTP credentials live on the backend; Android BuildConfig fields are empty.

public class EmailService {

    private static final java.util.concurrent.ExecutorService ACCOUNT_EMAILS =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "account-email"));

    public static void sendAccountNotification(Context context, String event,
                                               String recipient, String name, String details) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        if (!prefs.isServerMode() || prefs.getAuthToken() == null || prefs.getAuthToken().trim().isEmpty()) {
            Log.w(TAG, "Account email requires an authenticated server session");
            return;
        }
        Context appContext = context.getApplicationContext();
        ExistingStudentEnrollmentRepository owner = new ExistingStudentEnrollmentRepository(
                appContext, null, ExistingStudentEnrollmentRepository.identity(appContext));
        ACCOUNT_EMAILS.execute(() -> {
            try {
                if (!owner.sameIdentity()) return;
                JsonObject body = new JsonObject();
                body.addProperty("event", event);
                body.addProperty("recipient", recipient);
                body.addProperty("name", name);
                body.addProperty("details", details == null ? "" : details);
                SyncApiFactory.initialize(appContext);
                Response<JsonObject> response;
                synchronized (com.iritech.irissample.sync.worker.SyncWorkScheduler.class) {
                    if (!owner.sameIdentity()) return;
                    response = SyncApiFactory.createService(prefs).sendAccountNotification(body).execute();
                }
                if (!owner.sameIdentity()) return;
                if (!response.isSuccessful() || response.body() == null
                        || !response.body().has("sent") || !response.body().get("sent").getAsBoolean()) {
                    Log.w(TAG, "Account email was not sent (HTTP " + response.code() + ")");
                    showAccountEmailFailure(appContext, response.code() == 404 || response.code() == 405
                            ? "Máy chủ chưa hỗ trợ API gửi thư tài khoản." : UserErrorMessages.emailError(response));
                } else if ("student_account_created".equals(event)) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                        if (owner.sameIdentity()) AppNotice.makeText(appContext,
                                StudentInvitation.SENT, android.widget.Toast.LENGTH_LONG).show();
                    });
                }
            } catch (Exception error) {
                Log.w(TAG, "Account email was not sent", error);
                showAccountEmailFailure(appContext,
                        "Không kết nối được máy chủ để gửi email thông báo tài khoản.");
            }
        });
    }

    /** Tells the user that the account notification email failed; the account change itself is kept. */
    private static void showAccountEmailFailure(Context appContext, String message) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                AppNotice.makeText(appContext,
                        "Đã lưu tài khoản nhưng chưa gửi được email thông báo: " + message,
                        android.widget.Toast.LENGTH_LONG).show());
    }

    private static final long JOB_POLL_INTERVAL_MS = 2_000L;
    private static final int JOB_POLL_ATTEMPTS = 30;

    /**
     * Asks the server to email the attendance report of a subject. The server takes attendance
     * and the selected recipients from its database, answers 202 with a job_id, and the job is
     * polled via GET /jobs/{id} until it finishes. Dates are dd/MM/yyyy or yyyy-MM-dd; null omits.
     */
    public static void sendSubjectReport(Context context, String subjectId, String dateFrom,
                                         String dateTo, String[] selection, EmailCallback callback) {
        sendSubjectReport(context, subjectId, dateFrom, dateTo, selection, null, null, null, callback);
    }

    static void sendSubjectReport(Context context, String subjectId, String dateFrom, String dateTo,
                                  String[] selection, String slot, String deliveryId, String existingJob,
                                  EmailCallback callback) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        long generation = prefs.getSessionGeneration();
        if (!prefs.isServerMode() || prefs.getAuthToken() == null
                || prefs.getAuthToken().trim().isEmpty()) {
            if (callback != null) callback.onError("Cần đăng nhập máy chủ để gửi email báo cáo");
            return;
        }
        Context appContext = context.getApplicationContext();
        new Thread(() -> {
            boolean acceptedByServer = false;
            try {
                JsonObject body = new JsonObject();
                JsonArray selected = new JsonArray();
                for (String address : selection) selected.add(address);
                body.add("expected_recipients", selected);
                if (slot != null && slot.length() >= 8) {
                    body.addProperty("session_key", slot);
                    JsonArray boundaries = new JsonArray();
                    try (android.database.Cursor rows = DatabaseHelper.getInstance(appContext).getReadableDatabase()
                            .rawQuery("SELECT day FROM local_class_sessions WHERE subject_id=? AND day LIKE ? ORDER BY day",
                                    new String[]{subjectId, slot.substring(0, 8) + " %"})) {
                        while (rows.moveToNext()) boundaries.add(rows.getString(0));
                    }
                    body.add("session_boundaries", boundaries);
                }
                if (deliveryId != null) body.addProperty("delivery_id", deliveryId);
                String from = com.iritech.irissample.network.ReportJob.isoDate(dateFrom);
                String to = com.iritech.irissample.network.ReportJob.isoDate(dateTo);
                if (from != null) body.addProperty("date_from", from);
                if (to != null) body.addProperty("date_to", to);
                SyncApiFactory.initialize(appContext);
                com.iritech.irissample.sync.api.SyncApiService service = SyncApiFactory.createService(prefs);
                if (generation != prefs.getSessionGeneration())
                    throw new ReportEmailException("Phiên đăng nhập đã thay đổi.");
                String jobId = existingJob;
                if (jobId == null) {
                    Response<JsonObject> accepted = service.sendSubjectReport(subjectId, body).execute();
                    if (!accepted.isSuccessful())
                        throw new ReportEmailException(UserErrorMessages.emailError(accepted));
                    acceptedByServer = true;
                    jobId = com.iritech.irissample.network.ReportJob.jobId(accepted.body());
                    if (jobId.isEmpty())
                        throw new ReportEmailException("Máy chủ chưa trả mã tác vụ gửi báo cáo");
                    if (callback != null) callback.onAccepted(jobId);
                }
                acceptedByServer = true;
                for (int attempt = 0; attempt < JOB_POLL_ATTEMPTS; attempt++) {
                    Thread.sleep(JOB_POLL_INTERVAL_MS);
                    Response<JsonObject> status = service.getJob(jobId).execute();
                    if (!status.isSuccessful())
                        throw new ReportEmailException(UserErrorMessages.emailError(status));
                    switch (com.iritech.irissample.network.ReportJob.state(status.body())) {
                        case DONE:
                            if (!com.iritech.irissample.network.ReportJob.delivered(status.body(), selection.length)) {
                                acceptedByServer = false;
                                throw new ReportEmailException("Máy chủ chưa xác nhận gửi đủ người nhận. Hãy kiểm tra hộp thư trước khi gửi lại.");
                            }
                            if (callback != null) callback.onSuccess();
                            return;
                        case FAILED:
                            acceptedByServer = false;
                            throw new ReportEmailException("Máy chủ không gửi được email báo cáo");
                        default:
                    }
                }
                throw new ReportEmailException(
                        "Máy chủ vẫn đang gửi báo cáo, hãy kiểm tra lại hộp thư sau ít phút");
            } catch (ReportEmailException e) {
                Log.w(TAG, "Report email rejected: " + e.getMessage());
                if (callback != null && acceptedByServer) callback.onUnknown(e.getMessage());
                else if (callback != null) callback.onError(e.getMessage());
            } catch (Exception e) {
                Log.e(TAG, "Report email failed", e);
                if (callback != null) callback.onUnknown("Chưa xác nhận được email báo cáo. Vui lòng kiểm tra kết nối.");
            }
        }, "report-email").start();
    }

    private static final String TAG = "EmailService";

    /** Server answered, but not with a sent confirmation; message is safe to show. */
    private static final class ReportEmailException extends RuntimeException {
        ReportEmailException(String message) { super(message); }
    }
    
    // Brevo SMTP Configuration
    private static final String SMTP_HOST = "smtp-relay.brevo.com";
    private static final String SMTP_PORT = "587"; // TLS port
    
    // Legacy local SMTP path is disabled because credentials must not be in an APK.
    private static final String SMTP_USERNAME = BuildConfig.BREVO_SMTP_LOGIN;
    
    // These fields are intentionally empty in every Android build variant.
    private static final String SMTP_KEY = BuildConfig.BREVO_SMTP_KEY;
    private static final String SENDER_EMAIL = BuildConfig.BREVO_SENDER_EMAIL;
    private static final String SENDER_NAME = BuildConfig.BREVO_SENDER_NAME;

    private static boolean smtpAvailable() {
        return BuildConfig.DEBUG && !SMTP_USERNAME.isEmpty() && !SMTP_KEY.isEmpty()
                && !SENDER_EMAIL.isEmpty();
    }

    public static boolean canSendLocalResetEmail() {
        return smtpAvailable();
    }
    
    // Landing page redirect URL - GitHub Pages
    // Trang này sẽ tự động redirect đến app khi user click link trong email
    private static final String APP_REDIRECT_URL = "https://test-html-iota-henna.vercel.app/";
    
    /**
     * Gửi email đăng ký thành công cho người dùng tự đăng ký
     * @param recipientEmail Email người nhận
     * @param fullName Tên đầy đủ người nhận
     * @param role Vai trò (Super Admin / Admin)
     */
    public static void sendRegistrationSuccessEmail(String recipientEmail, String fullName, String role) {
        String subject = "Đăng ký tài khoản thành công - " + SENDER_NAME;
        String body = "<html><body style='font-family: Arial, sans-serif;'>" +
                "<p>Xin chào <strong>" + fullName + "</strong>,</p>" +
                "<p>Chúc mừng bạn đã đăng ký tài khoản <strong>" + role + "</strong> thành công trên hệ thống " + SENDER_NAME + ".</p>" +
                "<h3>Thông tin tài khoản:</h3>" +
                "<ul>" +
                "<li>Email: " + recipientEmail + "</li>" +
                "<li>Vai trò: " + role + "</li>" +
                "</ul>" +
                "<p>Bạn có thể đăng nhập vào hệ thống bằng email và mật khẩu đã đăng ký.</p>" +
                "<p style='margin-top: 20px;'>" +
                "<a href='" + APP_REDIRECT_URL + "' style='display: inline-block; padding: 12px 24px; background-color: #4CAF50; color: white; text-decoration: none; border-radius: 5px; font-weight: bold;'>" +
                "Đăng nhập ngay</a>" +
                "</p>" +
                "<div style='background-color: #f5f5f5; padding: 12px; margin: 15px 0; border-radius: 5px;'>" +
                "<p style='margin: 0; font-size: 13px; color: #555;'><strong>Lưu ý:</strong> Nếu nút không hoạt động, vui lòng:</p>" +
                "<ol style='margin: 8px 0 0 0; padding-left: 20px; font-size: 13px; color: #555;'>" +
                "<li>Mở ứng dụng <strong>Iris Sample</strong> trên thiết bị</li>" +
                "<li>Hoặc truy cập: <a href='" + APP_REDIRECT_URL + "' style='color: #667eea;'>" + APP_REDIRECT_URL + "</a></li>" +
                "</ol>" +
                "</div>" +
                "<p style='margin-top: 30px;'>Trân trọng,<br/>" + SENDER_NAME + "</p>" +
                "</body></html>";
        
        sendEmailHtml(recipientEmail, subject, body);
    }
    
    /**
     * Gửi email thông báo tài khoản được tạo bởi Super Admin
     * @param recipientEmail Email người nhận
     * @param fullName Tên đầy đủ
     * @param adminCode Mã số giảng viên
     */
    public static void sendAccountCreatedEmail(String recipientEmail, String fullName, String adminCode) {
        String subject = "Tài khoản giảng viên đã được tạo - " + SENDER_NAME;
        String body = "<html><body style='font-family: Arial, sans-serif;'>" +
                "<p>Xin chào <strong>" + fullName + "</strong>,</p>" +
                "<p>Quản trị viên đã tạo tài khoản giảng viên cho bạn trên hệ thống " + SENDER_NAME + ".</p>" +
                "<h3>Thông tin đăng nhập:</h3>" +
                "<ul>" +
                "<li>Email: " + recipientEmail + "</li>" +
                "<li><strong>Mã số giảng viên: " + adminCode + "</strong></li>" +
                "<li>Mật khẩu: <em>(Quản trị viên sẽ cung cấp trực tiếp cho bạn)</em></li>" +
                "</ul>" +
                "<div style='background-color: #fff3cd; border-left: 4px solid #ffc107; padding: 12px; margin: 15px 0;'>" +
                "<h4 style='margin-top: 0; color: #856404;'>LƯU Ý QUAN TRỌNG:</h4>" +
                "<ul style='margin-bottom: 0;'>" +
                "<li>Vui lòng liên hệ quản trị viên để nhận mật khẩu</li>" +
                "<li>Đăng nhập và đổi mật khẩu ngay sau lần đăng nhập đầu tiên</li>" +
                "<li>Không chia sẻ mật khẩu với bất kỳ ai</li>" +
                "<li>Xác thực bằng Device Lock (Vân tay/PIN thiết bị) khi thực hiện các thao tác quan trọng</li>" +
                "</ul>" +
                "</div>" +
                "<p style='margin-top: 20px;'>" +
                "<a href='" + APP_REDIRECT_URL + "' style='display: inline-block; padding: 12px 24px; background-color: #4CAF50; color: white; text-decoration: none; border-radius: 5px; font-weight: bold;'>" +
                "Đăng nhập ngay</a>" +
                "</p>" +
                "<div style='background-color: #f5f5f5; padding: 12px; margin: 15px 0; border-radius: 5px;'>" +
                "<p style='margin: 0; font-size: 13px; color: #555;'><strong>Lưu ý:</strong> Nếu nút không hoạt động, vui lòng:</p>" +
                "<ol style='margin: 8px 0 0 0; padding-left: 20px; font-size: 13px; color: #555;'>" +
                "<li>Mở ứng dụng <strong>Iris Sample</strong> trên thiết bị</li>" +
                "<li>Hoặc truy cập: <a href='" + APP_REDIRECT_URL + "' style='color: #667eea;'>" + APP_REDIRECT_URL + "</a></li>" +
                "</ol>" +
                "</div>" +
                "<p style='margin-top: 30px;'>Trân trọng,<br/>" + SENDER_NAME + "</p>" +
                "</body></html>";
        
        sendEmailHtml(recipientEmail, subject, body);
    }
    
    /**
     * Gửi email reset password với deep link
     * @param recipientEmail Email người nhận
     * @param token Reset token (UUID)
     */
    public static void sendPasswordResetEmail(String recipientEmail, String token) throws Exception {
        String subject = "Mã đặt lại mật khẩu - " + SENDER_NAME;
        String body = "<html><body><p>Mã đặt lại mật khẩu cho " + recipientEmail + ":</p>"
                + "<p style='font-size:24px;font-weight:bold'>" + token + "</p>"
                + "<p>Mở ứng dụng, nhập mã này ở màn hình Quên mật khẩu. Mã hết hạn sau 2 phút.</p>"
                + "<p>Nếu không yêu cầu đặt lại mật khẩu, hãy bỏ qua email này.</p></body></html>";
        sendEmailSync(recipientEmail, subject, body);
    }

    /** Send the password reset code through SMTP. */
    private static void sendEmailSync(String recipientEmail, String subject, String body) throws Exception {
        if (!smtpAvailable()) throw new IllegalStateException("Gửi email chưa được cấu hình cho bản này");
        // Cấu hình properties cho Brevo SMTP
        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true"); // TLS
        props.put("mail.smtp.starttls.required", "true");
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        props.put("mail.smtp.host", SMTP_HOST);
        props.put("mail.smtp.port", SMTP_PORT);
        props.put("mail.smtp.ssl.trust", SMTP_HOST);

        // Tạo session với Brevo SMTP authentication
        Session session = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(SMTP_USERNAME, SMTP_KEY);
            }
        });
        
        // Tạo message HTML
        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(SENDER_EMAIL, SENDER_NAME));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(recipientEmail));
        message.setSubject(subject);
        message.setContent(body, "text/html; charset=utf-8");
        
        // Gửi email
        Transport.send(message);
        
        Log.d(TAG, "Password reset email sent successfully to: " + recipientEmail);
    }
    
    /**
     * Gửi email thông báo Super Admin đã cập nhật thông tin tài khoản
     * @param recipientEmail Email Admin bị thay đổi thông tin
     * @param fullName Tên đầy đủ
     * @param changesDescription Mô tả những thay đổi
     */
    public static void sendAccountUpdatedEmail(String recipientEmail, String fullName, 
                                                String changesDescription) {
        String subject = "Thông tin tài khoản đã được cập nhật - " + SENDER_NAME;
        String body = "<html><body style='font-family: Arial, sans-serif;'>" +
                "<p>Xin chào <strong>" + fullName + "</strong>,</p>" +
                "<p>Quản trị viên đã cập nhật thông tin tài khoản của bạn trên hệ thống " + SENDER_NAME + ".</p>" +
                "<h3>Các thay đổi:</h3>" +
                "<p>" + changesDescription.replace("\n", "<br/>") + "</p>" +
                "<div style='background-color: #f8d7da; border-left: 4px solid #dc3545; padding: 12px; margin: 15px 0;'>" +
                "<p style='margin: 0; color: #721c24;'>Nếu bạn không yêu cầu thay đổi này, vui lòng liên hệ với quản trị viên ngay lập tức.</p>" +
                "</div>" +
                "<p style='margin-top: 20px;'>" +
                "<a href='" + APP_REDIRECT_URL + "' style='display: inline-block; padding: 12px 24px; background-color: #2196F3; color: white; text-decoration: none; border-radius: 5px; font-weight: bold;'>" +
                "Xem tài khoản</a>" +
                "</p>" +
                "<div style='background-color: #f5f5f5; padding: 12px; margin: 15px 0; border-radius: 5px;'>" +
                "<p style='margin: 0; font-size: 13px; color: #555;'><strong>Lưu ý:</strong> Nếu nút không hoạt động, truy cập: <a href='" + APP_REDIRECT_URL + "' style='color: #667eea;'>" + APP_REDIRECT_URL + "</a></p>" +
                "</div>" +
                "<p style='margin-top: 30px;'>Trân trọng,<br/>" + SENDER_NAME + "</p>" +
                "</body></html>";
        
        sendEmailHtml(recipientEmail, subject, body);
    }
    
    /**
     * Gửi email thông báo tài khoản đã bị xóa bởi Super Admin
     * @param recipientEmail Email Admin bị xóa
     * @param fullName Tên đầy đủ
     */
    public static void sendAccountDeletedEmail(String recipientEmail, String fullName) {
        String subject = "Tài khoản đã bị xóa - " + SENDER_NAME;
        String body = "<html><body style='font-family: Arial, sans-serif;'>" +
                "<p>Xin chào <strong>" + fullName + "</strong>,</p>" +
                "<p>Tài khoản giảng viên của bạn trên hệ thống " + SENDER_NAME + " đã bị quản trị viên xóa.</p>" +
                "<h3>Thông tin:</h3>" +
                "<ul>" +
                "<li>Email: " + recipientEmail + "</li>" +
                "<li>Trạng thái: <span style='color: #dc3545; font-weight: bold;'>Đã xóa</span></li>" +
                "</ul>" +
                "<div style='background-color: #f8d7da; border-left: 4px solid #dc3545; padding: 12px; margin: 15px 0;'>" +
                "<p style='margin: 0; color: #721c24;'>Bạn sẽ không thể đăng nhập vào hệ thống bằng tài khoản này nữa.</p>" +
                "</div>" +
                "<p>Nếu bạn cho rằng đây là một sai sót, vui lòng liên hệ với quản trị viên để được hỗ trợ.</p>" +
                "<p style='margin-top: 30px;'>Trân trọng,<br/>" + SENDER_NAME + "</p>" +
                "</body></html>";
        
        sendEmailHtml(recipientEmail, subject, body);
    }
    
    /**
     * Gửi email báo cáo điểm danh với file CSV đính kèm
     * @param recipients Danh sách email người nhận
     * @param subject Tiêu đề email
     * @param htmlBody Nội dung email HTML
     * @param csvFile File CSV đính kèm
     * @param callback Callback để thông báo kết quả
     */
    public static void sendAttendanceReportEmail(final String[] recipients, final String subject, 
                                                   final String htmlBody, final File csvFile,
                                                   final EmailCallback callback) {
        if (!smtpAvailable()) {
            if (callback != null) callback.onError("Gửi email chưa được cấu hình cho bản này");
            return;
        }
        new AsyncTask<Void, Void, Boolean>() {
            private Exception exception;
            
            @Override
            protected Boolean doInBackground(Void... params) {
                try {
                    // Cấu hình properties cho Brevo SMTP
                    Properties props = new Properties();
                    props.put("mail.smtp.auth", "true");
                    props.put("mail.smtp.starttls.enable", "true");
                    props.put("mail.smtp.starttls.required", "true");
                    props.put("mail.smtp.connectiontimeout", "10000");
                    props.put("mail.smtp.timeout", "10000");
                    props.put("mail.smtp.writetimeout", "10000");
                    props.put("mail.smtp.host", SMTP_HOST);
                    props.put("mail.smtp.port", SMTP_PORT);
                    props.put("mail.smtp.ssl.trust", SMTP_HOST);

                    // Tạo session với Brevo SMTP authentication
                    Session session = Session.getInstance(props, new Authenticator() {
                        @Override
                        protected PasswordAuthentication getPasswordAuthentication() {

                            return new PasswordAuthentication(SMTP_USERNAME, SMTP_KEY);
                        }
                    });
                    
                    // Tạo message
                    Message message = new MimeMessage(session);
                    message.setFrom(new InternetAddress(SENDER_EMAIL, SENDER_NAME));
                    
                    // Thêm tất cả recipients
                    InternetAddress[] addresses = new InternetAddress[recipients.length];
                    for (int i = 0; i < recipients.length; i++) {
                        addresses[i] = new InternetAddress(recipients[i]);
                    }
                    message.setRecipients(Message.RecipientType.TO, addresses);
                    message.setSubject(subject);
                    
                    // Tạo multipart message
                    Multipart multipart = new MimeMultipart();
                    
                    // Phần 1: HTML body
                    MimeBodyPart htmlPart = new MimeBodyPart();
                    htmlPart.setContent(htmlBody, "text/html; charset=utf-8");
                    multipart.addBodyPart(htmlPart);
                    
                    // Phần 2: CSV attachment
                    if (csvFile != null && csvFile.exists()) {
                        MimeBodyPart attachmentPart = new MimeBodyPart();
                        FileDataSource source = new FileDataSource(csvFile);
                        attachmentPart.setDataHandler(new DataHandler(source));
                        attachmentPart.setFileName(csvFile.getName());
                        multipart.addBodyPart(attachmentPart);
                    }
                    
                    // Set multipart content
                    message.setContent(multipart);
                    
                    // Gửi email
                    Transport.send(message);
                    
                    Log.d(TAG, "Attendance report email sent successfully to " + recipients.length + " recipients");
                    return true;
                    
                } catch (Exception e) {
                    Log.e(TAG, "Failed to send attendance report email", e);
                    exception = e;
                    return false;
                }
            }
            
            @Override
            protected void onPostExecute(Boolean success) {
                if (callback != null) {
                    if (success) {
                        callback.onSuccess();
                    } else {
                        callback.onError("Không thể gửi email báo cáo. Vui lòng kiểm tra kết nối và thử lại.");
                    }
                }
            }
        }.execute();
    }
    
    /**
     * Callback interface cho email sending
     */
    public interface EmailCallback {
        void onSuccess();
        void onError(String error);
        default void onAccepted(String jobId) { }
        default void onUnknown(String error) { onError(error); }
    }
    
    /**
     * Gửi email HTML bất đồng bộ
     * @param recipientEmail Email người nhận
     * @param subject Tiêu đề email
     * @param body Nội dung email HTML
     */
    private static void sendEmailHtml(final String recipientEmail, final String subject, final String body) {
        if (!smtpAvailable()) {
            Log.w(TAG, "Gửi email chưa được cấu hình cho bản này");
            return;
        }
        // Sử dụng AsyncTask để gửi email trong background thread
        new AsyncTask<Void, Void, Boolean>() {
            @Override
            protected Boolean doInBackground(Void... params) {
                try {
                    // Cấu hình properties cho Brevo SMTP
                    Properties props = new Properties();
                    props.put("mail.smtp.auth", "true");
                    props.put("mail.smtp.starttls.enable", "true"); // TLS
                    props.put("mail.smtp.starttls.required", "true");
                    props.put("mail.smtp.connectiontimeout", "10000");
                    props.put("mail.smtp.timeout", "10000");
                    props.put("mail.smtp.writetimeout", "10000");
                    props.put("mail.smtp.host", SMTP_HOST);
                    props.put("mail.smtp.port", SMTP_PORT);
                    props.put("mail.smtp.ssl.trust", SMTP_HOST);
                    
                    // Tạo session với Brevo SMTP authentication
                    Session session = Session.getInstance(props, new Authenticator() {
                        @Override
                        protected PasswordAuthentication getPasswordAuthentication() {
                            return new PasswordAuthentication(SMTP_USERNAME, SMTP_KEY);
                        }
                    });
                    
                    // Tạo message HTML
                    Message message = new MimeMessage(session);
                    message.setFrom(new InternetAddress(SENDER_EMAIL, SENDER_NAME));
                    message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(recipientEmail));
                    message.setSubject(subject);
                    message.setContent(body, "text/html; charset=utf-8");
                    
                    // Gửi email
                    Transport.send(message);
                    
                    Log.d(TAG, "Email sent successfully to: " + recipientEmail);
                    return true;
                    
                } catch (Exception e) {
                    Log.e(TAG, "Failed to send email to: " + recipientEmail, e);
                    return false;
                }
            }
            
            @Override
            protected void onPostExecute(Boolean success) {
                if (success) {
                    Log.i(TAG, "Email delivery completed successfully");
                } else {
                    Log.w(TAG, "Email delivery failed. Check SMTP configuration.");
                }
            }
        }.execute();
    }
}
