# Session Handoff — CP0

> **Current handoff (2026-12-02):** Read [AGENTS.md](../../AGENTS.md) and [current harness handoff](../../docs/harness/HANDOFF.md) first. Continue on `upgrade/phase1-integrity-access-continuation`; preserve dirty changes, no commit/push. Phase 0 approval wait below is historical; Phase 1–6 already approved. Native 1/1 and 17/17 later logs supersede old failures for their tested APK. All future device checks are DEFERRED_TO_USER; do not start/operate an emulator. Backend latest 42/42 + 136/136 passed. Initial Phase 2 staff profile implemented; Student accounts and remaining Phase 2–6 incomplete. Check live Gradle handle in current handoff before another build.

## Yêu cầu còn hiệu lực

Đọc `requirements.md`. Người dùng yêu cầu **audit toàn dự án và chờ duyệt kế hoạch trước khi sửa source**. Không commit/push, không reset/xóa DB, không destructive migration, không đổi SDK/ngưỡng Iris. Không sửa source trong đợt audit này.

## Working tree tại thời điểm audit

- Ban đầu nhánh `main`, HEAD `55bb7b74b2e9d04757bafe41409b99de7d98c0d5`; một thao tác bên ngoài đã commit/merge thành `0daffe7f181c1ddc0e92f8dc20fbb038a67e924d` trong khi audit. Tác vụ audit không commit/push và không coi cập nhật đó là duyệt Phase 1.
- Các sửa đổi trước đó về CSV mở picker ngay, biểu đồ không chồng nhãn, chọn sinh viên có sẵn đã nằm trong commit mới; không revert/stash/reset.
- `baseline.json` chứa git status/hash ban đầu. `source-integrity.json` đối chiếu 324 file: không đổi nội dung source; ba file khác hash do LF→CRLF. Một phần báo cáo audit cũng được thao tác bên ngoài đưa vào commit, tài liệu hoàn tất sau đó còn ở working tree.
- Chỉ tài liệu audit mới được tạo dưới `artifacts/phase0-audit/`; không đọc dump SQL/biometric/password người dùng để audit.

## Đã thực hiện trong Phase 0

- Inventory module/schema/navigation/test/config; đọc Android, backend, Iris/Face, auth/roles, sync, CRUD, CSV, backup và reporting.
- Lập audit, role matrix, 14 nhóm rủi ro tổng hợp cùng các finding bổ sung trong báo cáo con; checklist theo yêu cầu; kế hoạch Phase 1–6, files/migration/test/gates.
- Đọc bằng chứng JUnit cũ: 16 test/3 suite zero failures/errors, **không full suite** và không real Iris. Backend chỉ parse syntax tĩnh, không import app hoặc gọi DB/API.
- Không chạy build/test/runtime mới trong Phase 0; không migration/seed/API writes/DB backup/restore. Không thay đổi binary/model/threshold/SDK.

## Các điểm phải nhớ khi tiếp tục

1. **Student chưa có account/login/principal**, dù yêu cầu gọi là role hiện có. Không dùng checkin_password làm login mặc định.
2. **Iris runtime là scaffold bị comment**, face vector không phải Iris. Hardware E2E BLOCKED.
3. **Gỡ enrollment đang xóa history**. Retention chưa được duyệt; không chạy thử lên dữ liệu thật.
4. **API sync canonicalization khác nhau** có thể bỏ qua guard; cần test fixture trước fix. Admin DELETE Student còn lệch UI/policy.
5. **Demo dùng bảng thật**, report suy buổi từ ngày có checkin, không có explicit session; ca qua nửa đêm/row trùng ảnh hưởng thống kê.
6. **ImportCsvActivity ghi hai lượt** (StudentImport.save rồi loop cũ); không kết luận nhân đôi hồ sơ cùng mã nhưng có lỗi contract/counter/permission.
7. Cleanup admin face orphan, ảnh trước DB commit, backup/restore đồng thời sync và restore requeue toàn DB cần xử lý theo scope được duyệt.
8. `PERMISSIONS.md` cũ không phản ánh backend/persistent session/demo/email hiện tại. Audit tổng hợp là mốc thực tế; mã nguồn vẫn là bằng chứng cuối.

## Bước tiếp theo

**Chờ người dùng duyệt** `IMPLEMENTATION-PLAN.md` và trả lời các quyết định trong AUDIT mục 7 (ưu tiên student login, Iris hardware, retention, session rules). Không bắt đầu sửa code chỉ vì tài liệu đã ghi xong.

Sau duyệt: khởi tạo checkpoint CP1 trên working tree được giữ nguyên hoặc workspace cô lập phù hợp; lập test fixtures riêng. Triển khai tuần tự; verify và cập nhật checklist trước phase tiếp theo. Không tự commit/push nếu chưa có yêu cầu.

## Điều kiện dừng/ghi BLOCKED

- Chưa chốt schema/retention: không migration hoặc sửa xóa dữ liệu.
- Thiếu SDK/license/thiết bị Iris: không gọi test face/mock là Iris PASS.
- Không có DB/AVD test riêng: không chạy suite backend mặc định vào localhost đang chứa dữ liệu thật.
- Test lỗi/thiếu evidence: ghi FAIL/NOT RUN/BLOCKED, không tuyên bố phase xong.

## Chưa làm

Toàn bộ implementation Phase 1–6; full regression hiện tại; benchmark mới; security dynamic testing; real E2E Student; Iris hardware verification. Dự án chưa được chứng nhận sẵn sàng production.
