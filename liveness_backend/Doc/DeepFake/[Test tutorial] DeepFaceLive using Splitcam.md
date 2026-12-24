# HƯỚNG DẪN TEST TRUYỀN CAM ẢO QUA SPILTCAM LÊN WEBCAM 
---

**Note : Tài liệu này hướng dẫn cho Cách 1 - Download dùng môi trường ảo là Anaconda**  

#### Cách 1 : https://www.youtube.com/watch?v=wD4LlirH_zI&list=PLzy_Q7DGrpwqFqH-_PJU9FS14fPSNuZwI    

#### Cách 2 : Vui lòng quan sát tại chi tiết tài liệu hướng dẫn cài đặt DeepFaceLive dùng (.venv)

## 1. Chuẩn bị trước khi bắt đầu (Tạm tắt luồng & giải phóng Camera)

Trước khi cấu hình, cần tránh lỗi xung đột **`Device in use`** (vì webcam vật lý trên Windows chỉ cho 1 ứng dụng truy cập trực tiếp tại một thời điểm):

1. **Tạm tắt luồng camera trên Web / ứng dụng khác:** Đóng các tab trình duyệt, Zoom, Google Meet, Microsoft Teams hoặc ứng dụng Camera của Windows đang dùng webcam.
2. **Nếu đang mở sẵn DeepFaceLive hoặc SplitCam:**
   - Trong **DeepFaceLive**: tạm tắt nút nguồn ở `Camera source` (chuyển sang đỏ) hoặc tạm tắt `Stream output` nếu cần đổi thiết bị.
   - Trong **SplitCam**: **không** thêm nguồn webcam thật (`Integrated Camera`) vào SplitCam, chỉ thêm cửa sổ xuất hình từ DeepFaceLive để tránh tranh chấp camera.

---

## 2. Các ứng dụng cần tải và cài đặt

1. **Anaconda (Python Environment Manager):**
   - Tải tại: https://www.anaconda.com/download
   - Cài đặt bình thường trên Windows.
   
2. **Mã nguồn DeepFaceLive:**
   - Tải tại: https://github.com/iperov/DeepFaceLive (bấm **Code -> Download ZIP** rồi giải nén).
   
3. **SplitCam (Phần mềm tạo Camera ảo):**
   - Tải tại: https://splitcam.com/
   - Cài đặt để Windows có thiết bị camera ảo tên **`SplitCam (Windows Virtual Camera)`**.

---

## 3. Cài đặt môi trường Python chuẩn cho DeepFaceLive

Mở **Anaconda Prompt** và chạy lần lượt **từng dòng** dưới đây:

### Bước 3.1: Tạo môi trường Python 3.9

```cmd
conda create --name deepfake python=3.9 -y
conda activate deepfake
```

### Bước 3.2: Cài đúng bộ thư viện tương thích (tránh lỗi QtCore DLL)

```cmd
pip install numpy==1.23.5 h5py==3.9.0 numexpr==2.8.4 protobuf==3.20.3 opencv-python==4.8.0.74 opencv-contrib-python==4.8.0.74 onnx==1.14.0
pip install --force-reinstall PyQt6==6.5.1 PyQt6-Qt6==6.5.1 PyQt6-sip==13.5.1
```

### Bước 3.3: Cài bộ chạy AI (Chọn 1 trong 2)

- **Khuyên dùng (Tăng tốc bằng GPU — hỗ trợ NVIDIA, AMD & Intel tích hợp qua DirectX 12):**

  ```cmd
  pip install onnxruntime-directml==1.15.1
  ```

- **Nếu máy không có GPU tương thích (chỉ chạy CPU, sẽ khá giật):**

  ```cmd
  pip install onnxruntime==1.15.1
  ```

### Bước 3.4: Chuẩn bị ảnh mẫu

1. Vào thư mục `DeepFaceLive-master` đã giải nén, mở (hoặc tạo mới nếu chưa có) thư mục tên **`animatables`**.
2. Chép ảnh chân dung mẫu (định dạng **`.jpg`**, nhìn thẳng, rõ mặt) vào thư mục `animatables`.
   - **Quan trọng:** Đặt tên file **không dấu tiếng Việt, không khoảng trắng** (ví dụ: `mau1.jpg`, `mau2.jpg`).

---

## 4. Khởi chạy & Cấu hình DeepFaceLive

### Bước 4.1: Mở phần mềm
Trong **Anaconda Prompt** (đang ở môi trường `(deepfake)`), thay đường dẫn bằng thư mục thực tế trên máy bạn rồi chạy:

```cmd
cd /d "C:\Users\<TenUser>\Downloads\DeepFaceLive-master\DeepFaceLive-master"
python main.py run DeepFaceLive --userdata-dir "C:\Users\<TenUser>\Downloads\DeepFaceLive-master\DeepFaceLive-master"
```
*(Mẹo: Có thể lưu lệnh kích hoạt + chạy vào file `.bat` để nhấp đúp mở nhanh cho các lần sau).*

### Bước 4.2: Cấu hình các ô trên giao diện (Xanh = BẬT, Đỏ = TẮT) (có thể quan sát bằng thông số gửi kèm)
1. **Cột 1 — Nguồn đầu vào:**
   - Tắt **`File source`** (đỏ).
   - Bật **`Camera source`** (xanh) -> `Driver: DirectShow`, `Device index: 0` (webcam của máy), `Resolution: 640x480`.
2. **Cột 2 — Nhận diện & Căn chỉnh:**
   - **`Face detector`**: `Detector: YoloV5` (hoặc `CenterFace` cho nhẹ), `Window size: 320`, `Device`: chọn **Card đồ họa (GPU)** (hoặc `CPU` để nhường toàn bộ GPU cho phần Swap).
   - **`Face aligner`**: giữ mặc định (`From points`, `2,2`, `224`).
3. **Cột 3 — Điểm mốc & Ghép mặt:**
   - **`Face marker`**: `Device: CPU`.
   - Tắt **`Face animator`** (đỏ) và tắt **`Face swap (DFM)`** (đỏ).
   - Bật **`Face swap (Insight)`** (xanh):
     - `Device`: chọn **Card đồ họa (GPU)**.
     - `Face`: chọn file ảnh mẫu `.jpg` trong `animatables` *(lần đầu bật, đợi 1–2 phút trong cửa sổ lệnh để phần mềm tự tải model AI)*.
4. **Cột 4 — Tinh chỉnh & Tách cửa sổ Output:**
   - **`Face merger`**: giữ `Device: CPU`, tinh chỉnh `Face mask erode`, `Face mask blur`, `Face mask type` (`SRC` / `CELEB`), `Color transfer` (`rct`) và `Face opacity` cho tự nhiên.
   - **`Stream output`**:
     - Mục **`Source`**: đổi từ `--select--` sang **`Merged frame`**.
     - Mục **`Target delay`**: để `50` ms cho real-time (hoặc tăng lên `3000` nếu muốn trễ 3 giây).
     - Bấm nút **`window`** bên cạnh để tách ra cửa sổ riêng tên **`DeepFaceLive output`**.
   - Thu gọn 4 khung ảnh dưới cùng (`Source frame`, `Aligned face`, `Swapped face`, `Merged frame`) để giảm tải cho máy.

---

## 5. Truyền luồng qua SplitCam vào Trình duyệt Web

### Bước 5.1: Đưa cửa sổ vào SplitCam
1. Mở **SplitCam** *(không bấm nút `GO LIVE`)* .
2. Ở bảng **Lớp phương tiện (Media Layers)** bên trái, bấm dấu **`+`** -> chọn **Window** -> chọn cửa sổ **`DeepFaceLive output`**.
3. Dùng công cụ cắt khung (Crop) hoặc kéo các chấm góc để cắt bỏ **thanh tiêu đề trắng** ở trên và **viền đen** hai bên (hoặc chỉnh độ phân giải xuất của SplitCam về `640x480`).
4. **Quan trọng:** Không bấm thu nhỏ (**Minimize `—`**) cửa sổ `DeepFaceLive output` xuống thanh taskbar (có thể để trình duyệt đè lên trên, nhưng không được minimize vì Windows sẽ dừng vẽ khung hình).

### Bước 5.2: Chọn Camera ảo trên Trình duyệt Web
Mở một tab mới trên trình duyệt đang dùng rồi nhập địa chỉ cài đặt Camera tương ứng:
- **Cốc Cốc:** `coccoc://settings/content/camera`
- **Microsoft Edge:** `edge://settings/content/camera`
- **Google Chrome:** `chrome://settings/content/camera`

Tại danh sách thiết bị mặc định ở dòng trên cùng:
1. Đổi từ `Integrated Camera` sang **`SplitCam (Windows Virtual Camera)`** *(không chọn bản `SplitCam Vertical`)*.
2. Quay lại tab trang web kiểm thử (ví dụ `http://localhost:8000`) và nhấn **F5** để tải lại trang.

---

## 6. Khắc phục sự cố nhanh

| Lỗi gặp phải | Nguyên nhân | Cách xử lý |
| :--- | :--- | :--- |
| **`Device in use`** trên web | Web vẫn đang gọi webcam thật đang bị DeepFaceLive chiếm | Kiểm tra lại cài đặt Camera của trình duyệt đã chọn đúng `SplitCam (Windows Virtual Camera)` chưa, sau đó nhấn **F5** (hoặc đóng mở lại tab). |
| **Hình trên web bị đen / đứng yên** | Cửa sổ `DeepFaceLive output` bị thu nhỏ (minimize) hoặc chưa chọn `Merged frame` | Mở lại cửa sổ `DeepFaceLive output` lên màn hình (không minimize); kiểm tra `Stream output -> Source` đã là `Merged frame`. |
| **FPS quá thấp (0–2 FPS)** | Đang chạy bằng `CPU` | Cài `onnxruntime-directml==1.15.1`, chọn GPU trong `Face swap (Insight)`, cắm sạc laptop và bật chế độ nguồn *Best Performance*. |
| **Lỗi `DLL load failed while importing QtCore`** | Lệch phiên bản `PyQt6` và `PyQt6-Qt6` | Chạy lại `pip install --force-reinstall PyQt6==6.5.1 PyQt6-Qt6==6.5.1 PyQt6-sip==13.5.1`. |
