# Chạy backend và kiểm tra trong môi trường cô lập

Các lệnh PowerShell dưới đây chạy tại `backend`, trừ khi ghi khác. Đọc
[SECURITY-DEPLOYMENT.md](SECURITY-DEPLOYMENT.md) trước khi triển khai.
Trong đợt nâng cấp này chưa khởi động container hoặc migration bằng các lệnh
bên dưới. Không dùng chúng thay đổi database thật khi chưa có kế hoạch triển khai.

## Chuẩn bị

Cần Docker Engine và Docker Compose 2.24.4+ nếu dùng overlay phát triển
(`!override`). Kiểm tra phiên bản bằng `docker compose version`.
Để chạy unit test trên host, dùng Python 3.12 và môi trường ảo riêng với dependency
trong `server/requirements.txt` và `server/requirements-dev.txt`.
Dockerfile cũng dùng Python 3.12. CI backend chỉ chạy `tests/unit` trên SQLite/mock;
không kết nối database thật hoặc thay thế kiểm thử PostgreSQL/Redis.

```powershell
Copy-Item .env.example .env
```

Thay các placeholder trong `.env`, giữ file ngoài Git và hạn chế quyền đọc.
Compose yêu cầu `POSTGRES_PASSWORD`, `DATABASE_URL`, `SECRET_KEY`,
`REDIS_PASSWORD`, `REDIS_URL`. Mật khẩu trong `DATABASE_URL` phải khớp database
được chỉ định. Tạo mật khẩu Redis riêng bằng `secrets.token_hex(32)`; đặt cùng
trong `REDIS_PASSWORD` và phần mật khẩu của
`redis://attendance:<password>@redis:6379/0`. Không in secret ra log/chụp màn hình.
`TEST_*` chỉ dành cho môi trường test cô lập, không trỏ tới dịch vụ thật.

## Cấu hình mặc định

Kiểm tra cú pháp mà không cần Engine và không in cấu hình đã nội suy secret:

```powershell
docker compose --env-file .env.example -f docker-compose.yml config --quiet
```

File mặc định không bật reload, không mount mã nguồn và không mở cổng PostgreSQL
hoặc Redis ra host. API HTTP chỉ bind `127.0.0.1:5000`; triển khai truy cập từ xa
cần HTTPS reverse proxy trên host tin cậy. Đây là cấu hình nền, chưa phải chứng nhận
production: TLS, dependency, migrations, Redis/RQ và tải thực tế cần được xác minh.

Chỉ trong deployment được phép, sau khi xem các dịch vụ đang chạy và ảnh hưởng
đến dữ liệu hiện có:

```powershell
docker compose -f docker-compose.yml up -d --build
docker compose -f docker-compose.yml ps
curl.exe http://127.0.0.1:5000/health
```

HTTP health thành công chỉ chứng minh route phản hồi; không xác nhận đầy đủ
PostgreSQL, Redis, worker hoặc khả năng xử lý nghiệp vụ.

## Phát triển cục bộ

Chọn overlay rõ ràng trong mọi lệnh. Overlay bật source mount/reload và mở
PostgreSQL tại `127.0.0.1:5432`; Redis vẫn riêng tư.

```powershell
docker compose --env-file .env.example -f docker-compose.yml -f docker-compose.dev.yml config --quiet
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build
docker compose -f docker-compose.yml -f docker-compose.dev.yml ps
```

API mặc định vẫn ở localhost. Nếu cần ứng dụng debug/QA trên mạng phát triển truy
cập, đặt `DEV_API_BIND` thành địa chỉ giao diện host cụ thể và giới hạn firewall
cho mạng tin cậy. Thay đổi này chỉ có tác dụng khi chọn overlay dev; không dùng
để bỏ HTTPS cho bản release. Không dùng overlay dev trong production.

## Migration và tài khoản

Migration chỉ thực hiện sau khi xác minh đích `DATABASE_URL`, bản backup có thể
khôi phục và kế hoạch nâng cấp. Trên database cô lập đã được phép:

```powershell
docker compose -f docker-compose.yml exec api flask --app "app:create_app()" db upgrade
docker compose -f docker-compose.yml exec api flask --app "app:create_app()" db current
```

Không dùng số bảng cũ làm tiêu chí thành công; đối chiếu revision/schema với
`server/migrations`. `seed_admin.py` chỉ chấp nhận database PostgreSQL test
chuyên biệt dưới đây; tài khoản đã tồn tại được giữ nguyên. Không dùng script
này để cấp tài khoản thật. Bộ kiểm tra PostgreSQL nâng cấp có fixture riêng.

## Kiểm tra

`server/run_phase2_setup.py` đã ngừng hoạt động và luôn thoát lỗi trước mọi
migration, seed hoặc kết nối. Luồng cũ từng migration database chính trước khi
tách môi trường test. Dùng các lệnh bên dưới với đúng phạm vi tương ứng.

Unit test không cần dịch vụ ngoài, chạy từ `backend/server`:

```powershell
python -m pytest tests/unit -q
```

Một số kiểm tra cấu hình deployment cần Compose CLI hoặc Git shell; nếu thiếu
chúng, skip là NOT RUN. SQLite/mock không thay thế PostgreSQL, Redis hoặc thiết bị.

Không chạy `pytest` toàn bộ mặc định vào API/DB đang dùng: các bộ test tích hợp
có ghi dữ liệu. Trước khi chạy cần tách database, API, Redis và tài khoản test khỏi
môi trường thật; xác minh mọi URL/credential, không dùng dữ liệu cá nhân.
`server/tests/phase1/conftest.py` và `run_regression.py` giới hạn hostname
`iris-upgrade-test-db`, database `iris_phase1_test`; fixture có xóa dữ liệu test.
Chỉ chạy những bộ này trong môi trường dùng một lần đúng đích đã được chuẩn bị.
Không bỏ guard để dùng database có sẵn. Migration/concurrency và API HTTP tích hợp
vẫn cần bằng chứng riêng; API không phản hồi hoặc thiếu cấu hình là NOT RUN.

## Vận hành và lỗi thường gặp

- Kiểm tra dịch vụ hiện có trước khi khởi động hay dừng; không dừng tác vụ của
  người khác. Dùng cùng danh sách `-f` và project đã dùng khi khởi động.
- Mật khẩu PostgreSQL trong biến môi trường không đổi mật khẩu role đã lưu trong
  volume. Dùng quy trình đổi credential có kiểm soát; không xóa volume để chữa lỗi.
- Nếu cổng dev 5432 bận, đổi host port trong overlay cục bộ và cập nhật URL test
  tương ứng; giữ bind localhost. Không mở Redis để xử lý lỗi kết nối nội bộ.
- Job kẹt: kiểm tra worker và cấu hình Redis đồng bộ, không đưa log chứa secret
  vào báo cáo. Không suy ra worker hoạt động chỉ từ health API.
- Không chạy lệnh xóa volume/database trong hướng dẫn này. Giữ backup và kiểm tra
  khôi phục trước mọi kế hoạch dọn dữ liệu.
