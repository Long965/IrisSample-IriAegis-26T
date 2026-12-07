package com.iritech.irissample;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

/**
 * Lớp bảo mật chống giả lập luồng camera (Stream Injection / Virtual Camera),
 * máy ảo (Emulator), thiết bị Root và các framework Hook (Frida, Xposed/LSPosed).
 */
public class StreamSecurityHelper {

    private static final String TAG = "StreamSecurityHelper";

    public static class SecurityCheckResult {
        public final boolean isSafe;
        public final String reason;

        public SecurityCheckResult(boolean isSafe, String reason) {
            this.isSafe = isSafe;
            this.reason = reason;
        }
    }

    /**
     * Kiểm tra toàn diện môi trường thiết bị trước khi mở Camera Liveness.
     */
    public static SecurityCheckResult checkEnvironment(Context context) {
        // Lớp 1: Chặn máy ảo

        if (isEmulator()) {
            Log.w(TAG, "Blocked: Emulator detected");
            return new SecurityCheckResult(false, "Phát hiện thiết bị giả lập (Emulator)! Không cho phép xác thực.");
        }

        // Lớp 2: Chặn thiết bị đã Root / Magisk
        if (isRooted()) {
            Log.w(TAG, "Blocked: Rooted device detected");
            return new SecurityCheckResult(false, "Phát hiện thiết bị đã Root! Không đảm bảo an toàn sinh trắc học.");
        }

        // Lớp 3: Chặn công cụ Hook / Camera ảo (VCAM, Xposed, LSPosed, Frida)
        String hookThreat = detectHookOrVirtualCam(context);
        if (hookThreat != null) {
            Log.w(TAG, "Blocked: Hook/VCAM detected - " + hookThreat);
            return new SecurityCheckResult(false, "Phát hiện công cụ can thiệp hệ thống / Camera ảo (" + hookThreat + ")!");
        }

        // Lớp 4: Kiểm tra phần cứng Camera & Cảm biến vật lý
        String hardwareIssue = checkCameraAndSensors(context);
        if (hardwareIssue != null) {
            Log.w(TAG, "Blocked: Hardware anomaly - " + hardwareIssue);
            return new SecurityCheckResult(false, hardwareIssue);
        }

        return new SecurityCheckResult(true, "An toàn");
    }

    // =========================================================================
    // LỚP 1: PHÁT HIỆN MÁY ẢO (EMULATOR)
    // =========================================================================
    public static boolean isEmulator() {
        String fingerprint = safeLower(Build.FINGERPRINT);
        String model = safeLower(Build.MODEL);
        String manufacturer = safeLower(Build.MANUFACTURER);
        String brand = safeLower(Build.BRAND);
        String device = safeLower(Build.DEVICE);
        String product = safeLower(Build.PRODUCT);
        String hardware = safeLower(Build.HARDWARE);
        String board = safeLower(Build.BOARD);

        boolean buildCheck = fingerprint.startsWith("generic")
                || fingerprint.startsWith("unknown")
                || fingerprint.contains("vbox")
                || fingerprint.contains("test-keys")
                || model.contains("google_sdk")
                || model.contains("emulator")
                || model.contains("android sdk built for x86")
                || model.contains("droid4x")
                || manufacturer.contains("genymotion")
                || manufacturer.contains("bluestacks")
                || manufacturer.contains("nox")
                || manufacturer.contains("ldplayer")
                || (brand.startsWith("generic") && device.startsWith("generic"))
                || product.equals("google_sdk")
                || product.contains("sdk_gphone")
                || product.contains("vbox86p")
                || product.contains("emulator")
                || product.contains("simulator")
                || hardware.contains("goldfish")
                || hardware.contains("ranchu")
                || hardware.contains("vbox86")
                || hardware.contains("nox")
                || hardware.contains("ttvm_x86")
                || board.contains("nox");

        if (buildCheck) {
            return true;
        }

        // Kiểm tra các file hệ thống đặc trưng của QEMU / Emulator
        String[] qemuFiles = {
                "/dev/socket/qemud",
                "/dev/qemu_pipe",
                "/system/lib/libc_malloc_debug_qemu.so",
                "/sys/qemu_trace",
                "/system/bin/qemu-props",
                "/dev/vboxguest",
                "/dev/vboxuser"
        };

        for (String path : qemuFiles) {
            if (new File(path).exists()) {
                return true;
            }
        }

        return false;
    }

    // =========================================================================
    // LỚP 2: PHÁT HIỆN ROOT
    // =========================================================================
    public static boolean isRooted() {
        String buildTags = Build.TAGS;
        if (buildTags != null && buildTags.contains("test-keys")) {
            return true;
        }

        String[] suPaths = {
                "/system/app/Superuser.apk",
                "/sbin/su",
                "/system/bin/su",
                "/system/xbin/su",
                "/data/local/xbin/su",
                "/data/local/bin/su",
                "/system/sd/xbin/su",
                "/system/bin/failsafe/su",
                "/data/local/su",
                "/su/bin/su",
                "/data/adb/magisk"
        };

        for (String path : suPaths) {
            if (new File(path).exists()) {
                return true;
            }
        }

        return false;
    }

    // =========================================================================
    // LỚP 3: PHÁT HIỆN HOOK (XPOSED / LSPOSED / FRIDA) & APP CAMERA ẢO (VCAM)
    // =========================================================================
    private static String detectHookOrVirtualCam(Context context) {
        // 3.1 Kiểm tra các package khả nghi đã cài trên máy
        String[] suspiciousPackages = {
                "com.example.vcam",
                "com.w2016561536.vcam",
                "de.robv.android.xposed.installer",
                "org.lsposed.manager",
                "io.github.lsposed.manager",
                "com.topjohnwu.magisk",
                "com.saurik.substrate",
                "com.zachspong.temprootremovejb",
                "com.ramdroid.appquarantine"
        };

        PackageManager pm = context.getPackageManager();
        for (String pkg : suspiciousPackages) {
            try {
                pm.getPackageInfo(pkg, 0);
                return pkg;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Không cài package này -> an toàn
            }
        }

        // 3.2 Kiểm tra bộ nhớ tiến trình (/proc/self/maps) tìm thư viện inject (Frida, Xposed)
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String lower = line.toLowerCase(Locale.US);
                if (lower.contains("frida") || lower.contains("xposed") || lower.contains("lsposed") || lower.contains("substrate")) {
                    return "Memory Hook";
                }
            }
        } catch (Exception ignored) {
            // Một số bản Android mới hạn chế đọc /proc/self/maps -> bỏ qua để tránh crash
        }

        return null;
    }

    // =========================================================================
    // LỚP 4: KIỂM TRA PHẦN CỨNG CAMERA & CẢM BIẾN VẬT LÝ
    // =========================================================================
    private static String checkCameraAndSensors(Context context) {
        // 4.1 Kiểm tra cảm biến gia tốc (máy thật luôn có, nhiều môi trường giả lập bị thiếu)
        SensorManager sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager == null || sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) {
            return "Thiết bị thiếu cảm biến vật lý tiêu chuẩn (Accelerometer).";
        }

        // 4.2 Kiểm tra Camera2 API: phát hiện camera ngoài (External / USB Virtual Camera)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                CameraManager cameraManager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
                if (cameraManager == null) {
                    return "Không thể truy cập dịch vụ Camera hệ thống.";
                }

                boolean hasFrontCamera = false;
                for (String cameraId : cameraManager.getCameraIdList()) {
                    CameraCharacteristics chars = cameraManager.getCameraCharacteristics(cameraId);
                    Integer facing = chars.get(CameraCharacteristics.LENS_FACING);

                    if (facing != null && facing == CameraCharacteristics.LENS_FACING_EXTERNAL) {
                        return "Phát hiện nguồn Camera ngoài / Camera ảo (External Camera)!";
                    }
                    if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                        hasFrontCamera = true;
                    }
                }

                if (!hasFrontCamera) {
                    return "Không tìm thấy Camera trước hợp lệ trên thiết bị.";
                }
            } catch (Exception e) {
                Log.e(TAG, "Error checking camera hardware", e);
            }
        }

        return null;
    }

    private static String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.US);
    }
}