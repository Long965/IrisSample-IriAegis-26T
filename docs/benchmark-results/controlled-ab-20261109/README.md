# Controlled A/B benchmark - 2026-11-09

Thư mục này chứa dữ liệu benchmark có kiểm soát cho baseline `10263bd` và after `f09f13c`.

## Phương pháp

- Cùng một emulator đang chạy: `Medium_Phone_API_37.0`, x86_64, API 37, 6 cores, 2048 MB RAM.
- Build APK riêng cho từng variant, cài xen kẽ `baseline -> after` trong cùng một session.
- Trước mỗi lượt: `adb install -r -t`, `pm clear`, `logcat -c`.
- Chạy trực tiếp bằng `am instrument`, không chạy Gradle trong lúc đo để tránh host load.
- Mỗi lượt chạy `FaceBenchmarkTest`: warm-up 10, đo 100 iteration x 3 session cho mỗi scenario `112x112` và `640x480`; đo RAM bằng `Debug.MemoryInfo` + PSS.
- Dữ liệu tốc độ chỉ dùng các lượt có host ổn định. Các lượt bị host throttle (mean ~31-38 ms) bị loại khỏi kết luận tốc độ.

## Biến thể

- `baseline`: commit `10263bd`, không có LeakCanary.
- `after-nolc`: commit `f09f13c`, đã tạm bỏ cả hai dòng `debugImplementation` LeakCanary trong lúc build APK để so sánh công bằng. Source đã được restore sau khi build.
- `after-debug-leakcanary`: commit `f09f13c`, giữ nguyên LeakCanary debug.
- `mid-nolc`: commit `fa9976d`, tạm bỏ LeakCanary để đo RAM. Các lượt đo tốc độ mid-nolc trùng thời điểm host throttle nên không dùng để kết luận tốc độ.

## File

- `speed-no-leakcanary.csv`, `memory-no-leakcanary.csv`: so sánh chính baseline vs after.
- `speed-with-leakcanary-debug.csv`, `memory-with-leakcanary-debug.csv`: cho thấy ảnh hưởng của LeakCanary debug.
- `memory-mid-nolc.csv`: RAM của mid sau khi loại LeakCanary.
- `no-leakcanary/`, `with-leakcanary-debug/`, `mid-nolc-memory/`: logcat và kết quả instrumentation gốc.

## Lưu ý

- Đây là số liệu emulator x86_64, không đại diện cho ARM thật.
- Chênh lệch tốc độ giữa baseline và after rất nhỏ (~0.2-0.3 ms, tương đương ~2%), nằm trong dao động của emulator.
- LeakCanary debug làm tăng PSS khoảng 4 MB và che mất phần giảm RAM nhỏ của bản after.
