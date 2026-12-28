package com.iritech.irissample;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Legacy add-only semantics, with explicit partial results and authorization at each write. */
final class TeacherCsvImport {
    interface Permission { boolean allowed(); }
    interface Progress { void update(int processed, int total); }
    interface Notification { void created(TeacherCsvParser.Row row); }
    static final String PERMISSION_CHANGED = "Quyền nhập CSV đã thay đổi. Vui lòng mở lại màn hình.";
    static final class Result {
        int added, existing, failed;
        final List<String> errors = new ArrayList<>();
        String summary() {
            StringBuilder message = new StringBuilder("Thêm mới: ").append(added)
                    .append("\nĐã tồn tại, bỏ qua: ").append(existing)
                    .append("\nKhông nhập được: ").append(failed);
            for (int i = 0; i < Math.min(20, errors.size()); i++) message.append('\n').append(errors.get(i));
            if (errors.size() > 20) message.append("\nChỉ hiển thị tối đa 20 lỗi.");
            return message.toString();
        }
    }

    /** Checks existing records without writing or replacing any profile. */
    static void validateExisting(TeacherCsvParser.Result preview, DatabaseHelper db, Permission permission) {
        synchronized (DatabaseWriteLock.class) {
            if (!permission.allowed()) throw new IllegalStateException(PERMISSION_CHANGED);
            Iterator<TeacherCsvParser.Row> iterator = preview.rows.iterator();
            while (iterator.hasNext()) {
                TeacherCsvParser.Row row = iterator.next();
                if (!permission.allowed()) throw new IllegalStateException(PERMISSION_CHANGED);
                if (db.isEmailExists(row.email) || db.isAdminCodeExists(row.code)) {
                    iterator.remove(); preview.error(row.line, "Email hoặc mã giảng viên đã tồn tại; không ghi đè");
                }
            }
        }
    }

    static int notifySynced(List<TeacherCsvParser.Row> inserted, DatabaseHelper db, boolean synced,
                            Permission permission, Notification notification) {
        if (!synced) return 0;
        int dispatched = 0;
        for (TeacherCsvParser.Row row : inserted) {
            if (!permission.allowed()) break;
            try (android.database.Cursor c = db.getReadableDatabase().rawQuery(
                    "SELECT 1 FROM admin a WHERE a.email=? AND a.uuid IS NOT NULL "
                    + "AND NOT EXISTS (SELECT 1 FROM sync_outbox o WHERE o.table_name='admin' "
                    + "AND o.uuid=a.uuid AND o.status IN ('PENDING','FAILED'))",
                    new String[]{row.email})) {
                if (!c.moveToFirst() || !permission.allowed()) continue;
                notification.created(row);
                dispatched++;
            }
        }
        return dispatched;
    }

    static Result save(TeacherCsvParser.Result preview, DatabaseHelper db, Permission permission,
                       Progress progress, Notification notification) {
        Result result = new Result();
        result.failed = preview.invalid; result.errors.addAll(preview.errors);
        int total = preview.rows.size();
        for (int i = 0; i < total; i++) {
            TeacherCsvParser.Row row = preview.rows.get(i);
            boolean inserted = false;
            synchronized (DatabaseWriteLock.class) {
                if (!permission.allowed()) {
                    result.failed += total - i;
                    result.errors.add(PERMISSION_CHANGED);
                    break;
                }
                try {
                    // Another import can add an account after preview. Never overwrite it.
                    if (db.isEmailExists(row.email) || db.isAdminCodeExists(row.code)) {
                        result.existing++;
                        result.errors.add("Dòng " + row.line + ": Email hoặc mã giảng viên đã tồn tại; không ghi đè");
                    } else if (db.insertAdmin(row.email, row.password, row.name, null,
                            row.phone.isEmpty() ? null : row.phone, null, null, null,
                            row.code.isEmpty() ? null : row.code)) {
                        result.added++; inserted = true;
                    } else {
                        result.failed++; result.errors.add("Dòng " + row.line + ": Không thể lưu giảng viên");
                    }
                } catch (RuntimeException failure) {
                    result.failed++; result.errors.add("Dòng " + row.line + ": Không thể lưu giảng viên");
                }
            }
            // Notification failure does not undo a committed account or report it as a failed insert.
            if (inserted && permission.allowed()) {
                try { notification.created(row); } catch (RuntimeException ignored) { }
            }
            progress.update(i + 1, total);
        }
        return result;
    }
}
