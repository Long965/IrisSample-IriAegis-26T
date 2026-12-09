## Latest UI review - 2026-12-06

User requested a full UI omission review after the main merge and first UI polish. Current work/status: [HANDOFF.md](HANDOFF.md). Review matrix: [ui-review-20261206.md](../../artifacts/phase1/ui-review-20261206.md). Static inventory covers29 manifest Activities and11 new UI classes; review COMPLETE with276 targeted JVM/Robolectric cases and build/lint PASS (0 errors/669 warnings); visual/runtime/device acceptance remains NOT RUN. Current APK is not installed by this review. Historical853-test totals below precede the main merge and both UI follow-ups; do not present them as current-source acceptance. No new Goal, commit/push or device test.

# Tiếp tục trong phiên Codex VS Code đang chạy

## Tiến độ hiện tại — 2026-12-06

**READY_FOR_USER_DEVICE_TEST; workflow CLOSED.** Android853 tests and debug build/lint completed; backend189 tests +33 subtests passed in isolation. See [HANDOFF.md](HANDOFF.md), [final evidence](../../artifacts/phase1/p6-final-verification-handoff.md), [requirement matrix](../../artifacts/phase1/p6-final-acceptance-reconciliation.md) and [user-device checklist](USER-DEVICE-TEST.md). Device/live-runtime acceptance remains NOT RUN; real Iris MISSING/BLOCKED. The continuation instructions below are historical and inactive after closure.

Các hướng dẫn tiếp tục bên dưới là lịch sử vận hành của cùng đợt nâng cấp; không tạo Goal, phiên viết code hoặc lượt build thứ hai khi tác vụ hiện tại còn chạy.

Chỉ áp dụng đợt nâng cấp này tại D:\HKDN\IrisSample-Android-Team2.
Không mở một tác vụ viết code song song. Không bắt đầu lại Phase 0.

Gửi nội dung sau vào chính phiên Codex đang làm dự án:

```text
Cập nhật hướng dẫn: đọc lại AGENTS.md và docs/harness/HANDOFF.md vừa được sửa.
Kiểm tra tiến độ thực tế cùng ledger/checklist và log mới nhất rồi tiếp tục phần chưa xong trong phạm vi đã duyệt, không audit lại từ đầu.
Không khởi động máy ảo hoặc chạy test thiết bị; tôi sẽ test máy ảo sau. Chỉ chạy build/lint/unit/headless/isolated backend thích hợp.
Lưu checkpoint sau mỗi nhiệm vụ và trước khi nén ngữ cảnh. Dùng cơ chế compact có sẵn; không coi /compact là lệnh shell hay cách hồi quota.
Khi quota cạn, lưu mốc reset nếu có và dùng cơ chế chờ/thử lại của client nếu hỗ trợ; khi được chạy lại thì tiếp tục từ checkpoint, không làm lại.
Tiếp tục các Phase đã duyệt đến khi hoàn tất code và kiểm tra được phép. Bàn giao danh sách test thiết bị cho tôi; không ghi PASS với phần chưa chạy. Không commit/push.
```

Nếu chưa có Goal và menu của bản extension hỗ trợ, dùng /goal với mục tiêu tiếp tục các Phase đã duyệt theo HANDOFF.md. Nếu đã có Goal, cập nhật mục tiêu thay vì tạo tác vụ trùng.

## Nén ngữ cảnh

Trong khung chat Codex, lệnh /compact nén lịch sử thành bản tóm tắt để giải phóng ngữ cảnh, không hoàn lại quota đã dùng. Lưu checkpoint trước khi nén.
Viết câu 'hãy /compact' trong file chỉ là hướng dẫn; không chứng minh lệnh đã được thực thi. Agent chỉ tự gọi được khi client/tool cung cấp khả năng tương ứng.

## Quota và khôi phục

Yêu cầu mong muốn: hết quota thì chờ, có lại thì tiếp tục đến khi xong.
Giới hạn thực tế: bộ file này không cài bộ đánh thức VS Code và không bảo đảm extension tự tiếp tục khi quota reset. Goal cũng không vượt hạn mức hoặc tự mở lại ứng dụng.
Nếu extension tự chờ/thử lại thì giữ nguyên phiên. Nếu nó đã dừng, mở lại đúng phiên và gửi:

```text
Tiếp tục từ AGENTS.md và docs/harness/HANDOFF.md, kiểm tra trạng thái mới nhất rồi làm tiếp. Không máy ảo, không làm lại phần đã xong.
```

Không đổi cấu hình toàn cục, cài service/lịch chạy, tự đổi tài khoản hoặc tạo thêm runner.
Giữ VS Code mở và máy hoạt động. Kết thúc/hủy đợt này: Status: CLOSED trong HANDOFF.md.

## Temporary configuration at closure

Only the temporary model_auto_compact_token_limit=64000 entry and its associated comments were removed from project .codex/config.toml. No global configuration change or quota-reset watcher. Earlier reload/continuation instructions above are historical.
