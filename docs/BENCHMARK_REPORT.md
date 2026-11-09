# BÁO CÁO BENCHMARK EDGE AI - IRISSAMPLE ANDROID

**Dự án:** IrisSample-Android-Team2  
**Branch thực hiện:** `benchmark/edge-ai-report`  
**Ngày báo cáo:** 10/11/2026  
**Ngày đo:** 09/11/2026 - 10/11/2026  
**Người thực hiện:** Person 4 - Benchmark & Report

---

## 1. Mục tiêu

Báo cáo này đo hai việc khác nhau:

1. Hiệu năng tuyệt đối của bản hiện tại trên điện thoại Android ARM: thời gian trích xuất vector 192 chiều bằng MobileFaceNet, và RAM trước/sau khi load model, sau 100 lần inference, sau khi đóng model, qua 20 chu kỳ tạo/đóng model.
2. Ảnh hưởng tương đối của memory leak fix và tối ưu MobileFaceNet, đo bằng controlled A/B trên emulator x86_64 giữa baseline, mid và after.

| Mốc                 | Commit    | Mô tả                                                                                                        |
| :------------------ | :-------- | :----------------------------------------------------------------------------------------------------------- |
| Baseline            | `10263bd` | Trước memory leak fix và trước tối ưu MobileFaceNet                                                          |
| Mid                 | `fa9976d` | Sau memory leak fix, trước tối ưu MobileFaceNet                                                              |
| After               | `f09f13c` | Sau cả memory leak fix và tối ưu MobileFaceNet                                                               |
| After trên máy thật | `9a7334f` | Cùng mã inference với `f09f13c`. Commit này chỉ thêm `arm64-v8a` vào ABI debug và sửa script chọn serial ADB |

Số liệu mili giây trên điện thoại là số liệu hiệu năng tuyệt đối. Số liệu chênh lệch giữa baseline và after chỉ có trên emulator, dùng để so sánh phiên bản với nhau.

---

## 2. Môi trường đo

### 2.1. Điện thoại

| Thành phần       | Giá trị                                         |
| :--------------- | :---------------------------------------------- |
| Model            | Xiaomi M2007J3SG (Mi 10T Pro)                   |
| Serial           | `e44e24e5`                                      |
| Hệ điều hành     | Android 12 / API 31                             |
| SoC              | Qualcomm Snapdragon 865, `SM8250`, board `kona` |
| ABI chạy         | `arm64-v8a`                                     |
| CPU              | 8 cores                                         |
| Heap limit       | 256 MB                                          |
| Nguồn lúc đo     | USB, pin 97% trước và sau                       |
| Nhiệt độ pin     | 30.7°C trước, 31.0°C sau                        |
| Điều kiện script | Airplane mode bật, animation scale = 0          |

### 2.2. Emulator dùng cho so sánh phiên bản

| Thành phần   | Giá trị                               |
| :----------- | :------------------------------------ |
| AVD          | `Medium_Phone_API_37.0`               |
| Hệ điều hành | Android 17 / API 37                   |
| Kiến trúc    | x86_64                                |
| CPU emulator | 6 cores                               |
| RAM emulator | 2048 MB                               |
| Heap limit   | 336 MB                                |
| Emulator     | 37.2.12.0                             |
| GPU mode     | `swiftshader_indirect`, chạy headless |

### 2.3. Host

| Thành phần        | Giá trị              |
| :---------------- | :------------------- |
| OS                | Windows 11           |
| CPU               | Intel Core i5-12450H |
| RAM               | 15.6 GB              |
| Tăng tốc emulator | WHPX                 |
| Power scheme      | Balanced             |

### 2.4. Build trên điện thoại

- Debug build, không minify, có LeakCanary.
- ABI debug: `x86`, `x86_64`, `arm64-v8a`. Máy thật nạp `arm64-v8a`.
- App ID: `com.iritech.android.irissample`.
- Test package: `com.iritech.android.irissample.test`.
- Test runner: `androidx.test.runner.AndroidJUnitRunner`.
- Test class: `com.iritech.irissample.FaceBenchmarkTest`.
- Kết quả: 5/5 test pass.

LeakCanary chỉ có trong debug. Trên emulator, dependency này làm tăng tổng PSS khoảng 4-4.5 MB và gần như không đổi tốc độ. Vì vậy tốc độ trên điện thoại dùng được cho bản debug hiện tại. Tổng PSS trên điện thoại gồm cả LeakCanary. Native PSS phản ánh bộ nhớ model/TFLite sát hơn.

---

## 3. Phương pháp đo

### 3.1. Benchmark test

File test: `app/src/androidTest/java/com/iritech/irissample/FaceBenchmarkTest.java`

Ảnh đầu vào là bitmap một màu, tạo trong test. Đây là microbenchmark của `FaceMatchHelper.extract()`, không phải khung hình camera.

| Test                        | Nội dung                                                     |
| :-------------------------- | :----------------------------------------------------------- |
| `benchmark112x112()`        | Đo extract vector với ảnh đầu vào 112x112                    |
| `benchmark640x480()`        | Đo extract vector với ảnh đầu vào 640x480                    |
| `benchmarkMemory()`         | Đo RAM trước load, sau warm-up, sau 100 inference, sau close |
| `benchmarkModelLifecycle()` | Tạo/đóng model 20 chu kỳ, đo RAM mỗi 5 chu kỳ                |
| `verifyVectorContract()`    | Kiểm tra output đúng 192 chiều và giá trị hợp lệ             |

### 3.2. Cách đo tốc độ

- Warm-up: 10 lần.
- Đo: 100 lần mỗi session.
- Số session: 3.
- Tổng số phép đo mỗi scenario: 300 lần.
- Thời gian Java tổng: `System.nanoTime()` bao quanh `FaceMatchHelper.extract()`.
- Thời gian native: `Interpreter.getLastNativeInferenceDurationNanoseconds()`.
- `speed_summary` lấy median của 3 session.
- Kết quả ghi qua logcat với tag `AI_BENCHMARK`, gồm `mean`, `p50`, `p95`, `min`, `max`, `stddev`.

### 3.3. Cách đo RAM

- Dùng `Debug.MemoryInfo` và PSS.
- Các phase: `before_load`, `after_warmup`, `after_100`, `after_close`, `model_cycle_0/5/10/15/20`.
- Đơn vị: MB.
- `native_pss_mb` là phần native PSS.

### 3.4. Cách chạy trên điện thoại

Một lượt, commit `9a7334f`, qua Gradle `connectedDebugAndroidTest`:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-face-benchmark.ps1 -SkipEmulatorStart -SettleSeconds 15
```

Script chọn thiết bị đang kết nối, chờ boot, tắt animation, bật airplane mode, `pm clear`, rồi chạy đúng class `FaceBenchmarkTest`. Thư mục kết quả: `docs/benchmark-results/20261110-005436-9a7334f/`.

Lượt này chạy Gradle trong lúc đo. Trên điện thoại, độ lệch giữa các session vẫn dưới 0.04 ms, nên tải Gradle trên host không làm nhiễu CPU của máy.

### 3.5. Controlled A/B trên emulator

Các lần cold boot riêng lẻ trên emulator dao động rất lớn: có lượt khoảng 10-13 ms, có lượt cả ba phiên bản rơi xuống 31-38 ms khi host bị throttle. So sánh phiên bản vì vậy dùng controlled A/B:

1. Build APK riêng cho từng variant.
2. Giữ nguyên một emulator đang chạy.
3. Cài xen kẽ `baseline -> after` trong cùng session.
4. Trước mỗi lượt: `adb install -r -t`, `pm clear`, `logcat -c`.
5. Chạy trực tiếp bằng `am instrument`, không chạy Gradle trong lúc đo.
6. Lặp 3 chu kỳ, mỗi chu kỳ chạy baseline rồi after.

Để so sánh RAM công bằng, có thêm bản tạm không LeakCanary:

- Baseline `10263bd`: không có LeakCanary.
- Mid `fa9976d`: có 1 dependency LeakCanary. Bản `mid-nolc` tạm bỏ dòng đó.
- After `f09f13c`: có 2 dependency LeakCanary. Bản `after-nolc` tạm bỏ cả hai dòng `debugImplementation`.

Sau khi build xong, `app/build.gradle` được restore. Lượt điện thoại dùng đúng debug có LeakCanary của `9a7334f`.

---

## 4. Kết quả trên điện thoại

Commit `9a7334f`, debug có LeakCanary, Snapdragon 865, một lượt, 3 session x 100 lần.

### 4.1. Tốc độ

`speed_summary` là median của 3 session.

| Scenario |     Mean |      P50 |      P95 | Native mean | Stddev các session |
| :------- | -------: | -------: | -------: | ----------: | -----------------: |
| 112x112  | 18.22 ms | 18.19 ms | 18.45 ms |    16.30 ms |       0.12-0.17 ms |
| 640x480  | 18.59 ms | 18.58 ms | 18.82 ms |    16.30 ms |       0.14-0.19 ms |

Từng session:

| Scenario | Session |   Mean |    P50 |    P95 |    Min |    Max | Native mean |
| :------- | ------: | -----: | -----: | -----: | -----: | -----: | ----------: |
| 112x112  |       1 | 18.218 | 18.189 | 18.471 | 18.007 | 19.036 |      16.296 |
| 112x112  |       2 | 18.236 | 18.229 | 18.403 | 17.976 | 18.624 |      16.312 |
| 112x112  |       3 | 18.199 | 18.166 | 18.452 | 17.971 | 19.123 |      16.284 |
| 640x480  |       1 | 18.575 | 18.561 | 18.855 | 18.245 | 19.241 |      16.295 |
| 640x480  |       2 | 18.595 | 18.578 | 18.798 | 18.270 | 19.882 |      16.299 |
| 640x480  |       3 | 18.589 | 18.576 | 18.820 | 18.278 | 19.032 |      16.296 |

Nhận xét:

- Native mean của hai kích thước ảnh trùng nhau ở 16.30 ms. Model nhận tensor 112x112, nên phần inference không phụ thuộc kích thước bitmap gốc.
- Phần Java ngoài native là khoảng 1.92 ms với 112x112 và 2.29 ms với 640x480. Khoảng 0.37 ms thêm ở 640x480 nằm ở resize và tiền xử lý.
- Ba session lệch nhau dưới 0.04 ms. Trên máy này, một lượt 300 mẫu là ổn định.
- Cùng bản after, emulator x86_64 trong controlled A/B có mean khoảng 9.3 ms. Điện thoại chậm hơn khoảng hai lần. Số mili giây của emulator không dùng làm hiệu năng điện thoại.

### 4.2. RAM một lần load

| Phase       |      PSS | Java PSS | Native PSS | Heap used |
| :---------- | -------: | -------: | ---------: | --------: |
| Trước load  | 56.51 MB |  0.95 MB |    2.64 MB |   2.73 MB |
| Sau warm-up | 75.74 MB |  1.16 MB |   13.66 MB |   2.93 MB |
| Sau 100 lần | 75.75 MB |  1.16 MB |   13.66 MB |   2.93 MB |
| Sau close   | 59.67 MB |  1.16 MB |    2.54 MB |   2.93 MB |

Load model tăng native PSS khoảng 11.0 MB (2.64 MB lên 13.66 MB) và tổng PSS khoảng 19.2 MB. Sau 100 lần inference, PSS và native PSS đứng yên. Sau close, native PSS về 2.54 MB, sát mức trước load. Tổng PSS sau close còn 59.67 MB, cao hơn trước load 3.2 MB. Trên emulator, LeakCanary debug chiếm khoảng 4-4.5 MB PSS, nên phần còn lại sau close phù hợp với overhead của bản debug.

### 4.3. Vòng đời model

| Chu kỳ           |      PSS | Native PSS |
| :--------------- | -------: | ---------: |
| 0, trước khi tạo | 59.79 MB |    2.63 MB |
| 5                | 72.25 MB |   14.91 MB |
| 10               | 72.29 MB |   14.94 MB |
| 15               | 72.34 MB |   15.00 MB |
| 20               | 72.25 MB |   14.98 MB |

Từ chu kỳ 5 đến chu kỳ 20, tổng PSS giữ 72.25-72.34 MB và native PSS giữ 14.91-15.00 MB. Microbenchmark tạo/đóng `FaceMatchHelper` trên máy này không thấy PSS tăng tuyến tính.

### 4.4. Contract

`verifyVectorContract` báo `vector_length=192`, `valid=true`.

---

## 5. So sánh phiên bản trên emulator

Phần này chỉ so các commit với nhau. Đơn vị mili giây ở đây thấp hơn điện thoại và không phải hiệu năng ARM.

### 5.1. Baseline và after, không LeakCanary

Dữ liệu: 3 chu kỳ controlled A/B. Mỗi `speed_summary` là median của 3 session. Bảng lấy trung bình của 3 chu kỳ.

| Variant                           | 112x112 mean | 112x112 P95 | 112x112 native | 640x480 mean | 640x480 P95 | 640x480 native |
| :-------------------------------- | -----------: | ----------: | -------------: | -----------: | ----------: | -------------: |
| Baseline `10263bd`                |      9.57 ms |    11.70 ms |        8.08 ms |      9.98 ms |    12.13 ms |        8.34 ms |
| After `f09f13c`, không LeakCanary |      9.32 ms |    10.72 ms |        7.96 ms |      9.79 ms |    11.47 ms |        8.20 ms |
| Chênh lệch                        |     -0.25 ms |    -0.98 ms |       -0.12 ms |     -0.20 ms |    -0.66 ms |       -0.14 ms |
| Phần trăm                         |        -2.6% |       -8.4% |          -1.4% |        -2.0% |       -5.4% |          -1.7% |

Mean giảm khoảng 2%. P95 giảm khoảng 8.4% ở 112x112 và 5.4% ở 640x480. Chênh lệch tuyệt đối 0.1-0.3 ms nằm trong dao động của emulator. Controlled A/B cho thấy after nhanh hơn một cách nhất quán, với biên độ nhỏ.

### 5.2. LeakCanary debug

| Variant                      | 112x112 mean | 640x480 mean | PSS sau 100 lần | PSS sau close |
| :--------------------------- | -----------: | -----------: | --------------: | ------------: |
| Baseline `10263bd`           |      9.39 ms |      9.73 ms |        73.61 MB |      56.24 MB |
| After `f09f13c` + LeakCanary |      9.38 ms |      9.77 ms |        77.56 MB |      60.73 MB |
| Chênh lệch                   |     -0.01 ms |     +0.04 ms |        +3.95 MB |      +4.49 MB |

LeakCanary debug gần như không đổi tốc độ và làm tăng PSS khoảng 4 MB. Số PSS debug có LeakCanary không đại diện cho production.

### 5.3. Mid

Mid `fa9976d` có memory leak fix và chưa có tối ưu tốc độ. Các lượt standalone:

| Scenario |     Mean |      P95 | Native mean |
| :------- | -------: | -------: | ----------: |
| 112x112  | 10.18 ms | 13.80 ms |     8.62 ms |
| 640x480  | 10.40 ms | 13.66 ms |     8.65 ms |

Các số này không so trực tiếp với bảng 5.1. Mid debug có một LeakCanary, và các lượt mid-nolc sau đó rơi vào lúc host throttle.

### 5.4. RAM không LeakCanary

| Variant                           | After warm-up | After 100 | Native after 100 | After close | Native after close | Cycle 20 |
| :-------------------------------- | ------------: | --------: | ---------------: | ----------: | -----------------: | -------: |
| Baseline `10263bd`                |      73.08 MB |  73.66 MB |         15.56 MB |    56.27 MB |            3.10 MB | 63.13 MB |
| After `f09f13c`, không LeakCanary |      72.78 MB |  72.78 MB |         14.86 MB |    55.95 MB |            2.97 MB | 62.75 MB |
| Chênh lệch                        |      -0.30 MB |  -0.88 MB |         -0.70 MB |    -0.32 MB |           -0.13 MB | -0.38 MB |

After thấp hơn baseline khoảng 0.9 MB tổng PSS và 0.7 MB native PSS sau 100 lần. Baseline tăng khoảng 0.59 MB từ warm-up sang sau 100 lần. After đứng yên. Từ chu kỳ 5 đến chu kỳ 20, baseline tăng 0.14 MB và after tăng 0.11 MB. Mức này nằm trong nhiễu đo.

Mid không LeakCanary: sau 100 lần 73.78 MB, native 15.59 MB, sau close 56.44 MB, chu kỳ 20 là 63.17 MB. Mid gần baseline. Memory leak fix là singleton `FaceMatchHelper` trong app thật. Microbenchmark tạo và đóng helper trực tiếp chưa mô phỏng việc chuyển Activity.

---

## 6. Phân tích

Trên Snapdragon 865, một lần extract của bản after debug mất khoảng 18.2 ms với ảnh đã đúng kích thước model và 18.6 ms với ảnh 640x480. Phần native chiếm 16.3 ms. Ba trăm mẫu liên tiếp có P95 dưới 18.9 ms và độ lệch session dưới 0.2 ms.

Điện thoại chậm hơn khoảng hai lần so với emulator x86_64 ở lượt host ổn định, và ổn định hơn rất nhiều. Emulator có thể nhảy từ khoảng 10 ms lên 31-38 ms giữa các cold boot. Kết luận tuyệt đối lấy từ điện thoại. Kết luận “after có nhanh hơn baseline hay không” vẫn chỉ có từ controlled A/B trên emulator, với mức cải thiện khoảng 2% mean.

RAM trên điện thoại: model chiếm khoảng 11 MB native PSS, không tăng thêm sau 100 lần inference, và được trả lại sau close. Hai mươi chu kỳ tạo/đóng không để lại PSS tăng dần. Tổng PSS của lượt này gồm LeakCanary.

Chưa đo được trên điện thoại: baseline so với after, bản release không LeakCanary, máy tầm trung, pipeline CameraX, cold start, nhiệt độ CPU, pin tiêu thụ và frame drop.

---

## 7. Kết luận

Trên Xiaomi M2007J3SG, Android 12, Snapdragon 865, bản debug `9a7334f` có LeakCanary:

- Extract 112x112: median mean 18.22 ms, P95 18.45 ms, native 16.30 ms.
- Extract 640x480: median mean 18.59 ms, P95 18.82 ms, native 16.30 ms.
- Native PSS tăng khoảng 11 MB khi load model, không tăng sau 100 lần inference, và trở về mức trước load sau khi đóng model.
- Qua 20 chu kỳ, PSS giữ quanh 72.3 MB. Không thấy tăng tuyến tính trong microbenchmark này.
- Vector output đúng 192 chiều.
- 5/5 test pass. Pin giữ 97%. Nhiệt độ pin tăng 0.3°C.

Trên emulator, after không LeakCanary nhanh hơn baseline khoảng 2% mean và 5-8% P95, PSS sau 100 lần thấp hơn khoảng 0.9 MB. Mức đó nhỏ so với nhiễu emulator và chưa được lặp lại trên ARM.

> Trên Snapdragon 865, một lần trích xuất vector của bản hiện tại mất khoảng 18-19 ms và giữ ổn định qua 300 mẫu. Bộ nhớ native của model khoảng 11 MB và được giải phóng sau khi đóng. So sánh tối ưu giữa các commit vẫn chỉ có trên emulator, với cải thiện khoảng 2%. Cần thêm bản release không LeakCanary và ít nhất một máy tầm trung trước khi kết luận hiệu năng sản phẩm.

---

## 8. Khuyến nghị

1. Đo thêm máy tầm trung (Snapdragon 6xx/7xx, Dimensity 700-900 hoặc Exynos tương đương). Máy đã đo là flagship 2020.
2. Đo bản `release` hoặc `profileable`, không LeakCanary, trên cùng Xiaomi này để tách overhead debug khỏi số 18 ms.
3. Chạy baseline và after trên cùng một điện thoại, cài xen kẽ, nếu vẫn cần kết luận tối ưu có tác dụng trên ARM.
4. Chạy tối thiểu 50-100 chu kỳ camera, gồm CameraX, ImageProxy và chuyển bitmap.
5. Đo cold start, warm start, tần số CPU và mức tụt pin.
6. Mở/đóng `FaceCaptureActivity` nhiều lần rồi đo PSS của cả process để kiểm chứng singleton leak fix.
7. Giữ LeakCanary trong debug và loại khỏi mọi phép đo dùng làm số production.

---

## 9. Dữ liệu gốc

Lượt điện thoại:

- `docs/benchmark-results/20261110-005436-9a7334f/`
- Log chính: `logcat-benchmark.txt`
- Metadata thiết bị: `metadata.txt`, `device-getprop.txt`, `battery-before.txt`, `battery-after.txt`

So sánh phiên bản trên emulator: `docs/benchmark-results/controlled-ab-20261109/`

| File                               | Nội dung                                     |
| :--------------------------------- | :------------------------------------------- |
| `speed-no-leakcanary.csv`          | Tốc độ baseline vs after, không LeakCanary   |
| `memory-no-leakcanary.csv`         | RAM baseline vs after, không LeakCanary      |
| `speed-with-leakcanary-debug.csv`  | Tốc độ baseline vs after debug có LeakCanary |
| `memory-with-leakcanary-debug.csv` | RAM baseline vs after debug có LeakCanary    |
| `memory-mid-nolc.csv`              | RAM mid, không LeakCanary                    |
| `no-leakcanary/`                   | Logcat A/B chính                             |
| `with-leakcanary-debug/`           | Logcat A/B có LeakCanary                     |
| `mid-nolc-memory/`                 | Logcat mid-nolc                              |

Các lượt emulator standalone, chỉ để thấy dao động cold boot, không dùng làm kết luận:

- `docs/benchmark-results/20261109-232556-f09f13c/`
- `docs/benchmark-results/20261109-233446-f09f13c/`
- `docs/benchmark-results/20261109-233711-f09f13c/`
- `docs/benchmark-results/20261109-234506-f09f13c/`

---

## 10. Giới hạn

- Điện thoại mới có một mẫu, thuộc nhóm flagship. Chưa có máy tầm trung.
- Lượt điện thoại là debug có LeakCanary, một commit, một lần chạy. Chưa có A/B baseline/after trên ARM.
- Ảnh test là bitmap một màu, không phải khung camera.
- Chưa đo nhiệt độ CPU, dòng pin, frame drop hoặc jank.
- PSS có nhiễu và không thay cho profiling phân bổ bộ nhớ.
- Số mili giây của emulator thấp hơn điện thoại khoảng hai lần khi host ổn định, và có thể cao hơn ba lần khi host bị throttle.

---

## 11. Kiểm chứng build

Các lệnh sau đã chạy thành công trên emulator trong các lượt trước:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
.\gradlew.bat :app:lintDebug
```

Kết quả:

- Unit test: BUILD SUCCESSFUL.
- Build app debug: BUILD SUCCESSFUL.
- Build androidTest APK: BUILD SUCCESSFUL.
- Lint debug: BUILD SUCCESSFUL.
- Instrumentation trên emulator: 5/5 test pass cho baseline, mid và after.
- Instrumentation trên Xiaomi M2007J3SG, commit `9a7334f`: 5/5 test pass.
