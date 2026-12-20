const VIRTUAL_CAM_KEYWORDS = [
    "virtual", "obs", "splitcam", "manycam", "snap camera",
    "iriun", "droidcam", "epoccam", "xsplit", "youcam",
    "fake", "dummy", "screen", "capture", "ndi", "vcam", "webcamoid",
    ".y4m", ".mjpeg", ".mp4", ".avi", ".mkv", "file_device",
    // Capture Card / HDMI-to-USB (đã bỏ "usb video" để tránh chặn nhầm webcam thật)
    "hdmi", "cam link", "elgato", "avermedia",
    "ezcap", "magewell", "macrosilicon", "fhd capture",
    "video grabber", "uvc capture", "usb3.0 capture"
];

function checkWebStreamSecurity(mediaStream) {
    // Mở comment dòng dưới khi cần tắt tạm để test OBS / SplitCam / DeepFaceLive:
    // return { isSafe: true, reason: "Tạm tắt để test" };

    // Lớp 1: Kiểm tra luồng & tên thiết bị Camera ảo / Capture Card
    if (!mediaStream) {
        return { isSafe: false, reason: "Không tìm thấy luồng Camera hợp lệ." };
    }
    const videoTracks = mediaStream.getVideoTracks();
    if (!videoTracks || videoTracks.length === 0) {
        return { isSafe: false, reason: "Không có Video Track từ Camera." };
    }

    const track = videoTracks[0];
    const label = (track.label || "").toLowerCase();
/*
    for (const kw of VIRTUAL_CAM_KEYWORDS) {
        if (label.includes(kw)) {
            return {
                isSafe: false,
                reason: `Phát hiện Camera ảo / Thiết bị thu hình!`
            };
        }
    }
*/
    const settings = track.getSettings ? track.getSettings() : {};
    if (!settings.deviceId) {
        return { isSafe: false, reason: "Nguồn Camera không có định danh phần cứng hợp lệ." };
    }

    // Lớp 2: Chặn Bot/Selenium & JS Hook ghi đè getUserMedia (cả instance và prototype)
    if (navigator.webdriver) {
        return { isSafe: false, reason: "Phát hiện trình duyệt tự động hóa (WebDriver/Bot)!" };
    }

    try {
        const fnStr = Function.prototype.toString.call(navigator.mediaDevices.getUserMedia);
        const protoStr = window.MediaDevices
            ? Function.prototype.toString.call(MediaDevices.prototype.getUserMedia)
            : "[native code]";
        if (!fnStr.includes("[native code]") || !protoStr.includes("[native code]")) {
            return { isSafe: false, reason: "Phát hiện can thiệp mã nguồn trình duyệt (JS Hook)!" };
        }
    } catch (e) {
        return { isSafe: false, reason: "Không thể xác minh tính toàn vẹn của Camera API." };
    }

    return { isSafe: true, reason: "An toàn", cameraLabel: track.label };
}