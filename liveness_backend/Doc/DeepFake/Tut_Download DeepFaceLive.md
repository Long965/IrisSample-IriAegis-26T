
## HƯỚNG DẪN CÀI ĐẶT - SỬ DỤNG DEEPFACELIVE ĐỂ TEST TÍNH NĂNG DEEPFAKE AI VIDEO

## 1 - HƯỚNG DẪN CÀI ĐẶT :

### CÓ 2 CÁCH :

#### Cách 1 : Xem hướng dẫn cài sử dụng Anacoda quản lý môi trường : https://www.youtube.com/watch?v=wD4LlirH_zI&list=PLzy_Q7DGrpwqFqH-_PJU9FS14fPSNuZwI

#### Cách 2 : Cài bản portable - sử dụng .venv quản lý môi trường : 

## 2 - HƯỚNG DẪN CHO CÁCH 2 - DÙNG MÔI TRƯỜNG ẢO .VENV :

### 2.1 YÊU CẦU HỆ THỐNG :

**Hệ điều hành:** Windows 10/11 (64-bit) hoặc Linux.
- **Python:** Khuyến nghị **Python 3.8.10** hoặc **Python 3.10.x** (64-bit).
- **Git:** Đã cài đặt [Git](https://git-scm.com/downloads).

- **GPU (Khuyến nghị):**
  - Card **NVIDIA** hỗ trợ CUDA (từ GT 730 trở lên, khuyến nghị RTX 2070+ để đạt FPS cao).
  - Hoặc card **AMD / Intel / NVIDIA** hỗ trợ DirectX 12 (dùng DirectML trên Windows).
- **RAM:** Tối thiểu 4GB RAM (khuyến nghị 8GB–16GB+) và dung lượng ổ cứng trống đủ cho model.

- **Công cụ bổ sung (tùy chọn):**
  - **FFmpeg** (để đọc/ghi file video).
  - **OBS Studio** (nếu muốn xuất hình ảnh ra Virtual Camera để livestream hoặc gọi video).


### 2.2 CLONE DỰ ÁN TỪ GITHUB:

Mở **Powershell** / **Command Prompt (cmd)** Tại thư mục muốn lưu dự án (Ví dụ : Folder DeepFaceLive) sau đó chạy thứ tự lệnh sau:

    git clone https://github.com/iperov/DeepFaceLive.git  
    cd DeepFaceLive


Tạo và kích hoạt môi trường ảo - Dùng **.venv** :

### Trên windows (powershell) : 

    python -m venv .venv
    .\.venv\Scripts\Activate.ps1


### Trên Windows (cmd) :

    python -m venv .venv
    .venv\Scripts\activate.bat

### Trên Linux / macOS :
 
    python3 -m venv .venv
    source .venv/bin/activate

-----------

Sau khi kích hoạt thành công - cập nhật pip :

    python -m pip install --upgrade pip



### 2.3 CÀI ĐẶT CÁC THƯ VIỆN CẦN THIẾT :

2.3.1 - Cài đặt các thư viện cốt lõi :

```bash
pip install numpy==1.23.5 h5py numexpr protobuf==3.20.1 opencv-python==4.8.0.74 opencv-contrib-python==4.8.0.74 PyQt6==6.5.1 onnx==1.14.0
```

Lưu ý : 

> - Nếu dùng **Python 3.8**, có thể dùng `numpy==1.21.6`.
> - Nếu dùng **Python 3.10+**, nên dùng `numpy<2` (ví dụ `numpy==1.23.5` hoặc `1.26.4`) để tránh lỗi tương thích với OpenCV/ONNX cũ.


2.3.2 - Cài đặt thư viện chạy AI : 

Cách A: Máy có GPU NVIDIA (khuyến nghị – chạy nhanh nhất)
Cài đặt PyTorch hỗ trợ CUDA và `onnxruntime-gpu`:

```bash
pip install torch==1.13.1+cu117 torchvision==0.14.1+cu117 --extra-index-url https://download.pytorch.org/whl/cu117
pip install onnxruntime-gpu==1.15.1
```
*(Nếu dùng CUDA 11.8 hoặc CUDA 12.x trên hệ thống, hãy cài phiên bản `torch` và `onnxruntime-gpu` tương thích với CUDA driver trên máy).*

#### Cách B: Máy Windows dùng GPU AMD / Intel / DirectX 12 (DirectML)

```bash
pip install onnxruntime-directml==1.15.1
pip install torch torchvision
```

#### Cách C: Chỉ chạy bằng CPU (không có GPU rời)

```bash
pip install onnxruntime
pip install torch torchvision
```

### 3 - CHUẨN BỊ DỮ LIỆU ĐỂ GHÉP FILE MODEL 

Khi mới clone từ GitHub về, các file model lớn (như `S3FD.onnx`, `inswapper_128.onnx`, `w600k_r50.onnx`, `generator.onnx`, `lbfmodel.yaml`, ...) được chia nhỏ thành nhiều phần (`.part`). Bạn cần ghép chúng lại trước khi chạy:

    python main.py dev merge_large_files

### Tạo thư mục `userdata` (chứa cấu hình, ảnh mẫu và model khuôn mặt) 
Tạo thư mục `userdata` ngay trong thư mục `DeepFaceLive` (hoặc bất kỳ đâu bạn muốn):

```powershell
# Trên Windows (PowerShell)
mkdir userdata
mkdir userdata\dfm_models
Copy-Item -Recurse build\animatables userdata\animatables
Copy-Item -Recurse build\samples userdata\samples
```

```bash
# Trên Linux
mkdir -p userdata/dfm_models
cp -r build/animatables userdata/animatables
cp -r build/samples userdata/samples
```

> **Tải model khuôn mặt (`.dfm`):**
> Để sử dụng tính năng **Face Swap (DFM)**, bạn tải các file model `.dfm` (từ trang Release chính thức của DeepFaceLive hoặc tự train bằng DeepFaceLab) và chép vào thư mục `userdata/dfm_models/`.


## 4 - DANH SÁCH LỆNH CHẠY DEEPFACELIVE:

#### 1 - Kích hoạt môi trường ảo .venv 
Sau cho thấy (.venv) Đường dẫn thư mục  - Ví dụ :

    (.venv) E:\HKDN\DeepFaceLive>

#### 2 - Tiến hành chạy ( 2 lệnh gợi ý ): 

C1 : Chạy không dùng CUDA (GPU AMD/ Intel qua DirectML hoặc CPU: 

    cd DeepFaceLive
    python main.py run DeepFaceLive --userdata-dir ./userdata --no-cuda

C2 : Chạy bằng GPU NIVIDA (CUDA) :

    cd DeepFaceLive
    python main.py run DeepFaceLive --userdata-dir ./userdata --no-cuda


#### 3 - Kết quả : 

    (.venv) E:\HKDN\DeepFaceLive\DeepFaceLive>python main.py run DeepFaceLive --userdata-dir ./userdata --no-cuda
    Running DeepFaceLive.

Sau khi thấy xuất hiện **Running DeepFaceLive** - quan sát thanh taskbar rồi điều chỉnh thông số ( Bảng thông số sẽ được Nhóm 04 gửi kèm cùng ) 




