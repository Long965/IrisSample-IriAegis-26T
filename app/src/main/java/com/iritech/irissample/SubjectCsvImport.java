package com.iritech.irissample;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Write-free assignment decisions followed by an explicitly confirmed, add-only import. */
final class SubjectCsvImport {
    interface Permission { boolean allowed(); }
    interface Progress { void update(int processed, int total); }
    static final String PERMISSION_CHANGED = TeacherCsvImport.PERMISSION_CHANGED;

    static final class Entry {
        final SubjectCsvParser.Row row;
        final String instructorId;
        final boolean needsChoice;
        private Boolean assignSelf;
        Entry(SubjectCsvParser.Row row, String instructorId, boolean needsChoice) {
            this.row = row; this.instructorId = instructorId; this.needsChoice = needsChoice;
        }
        boolean pending() { return needsChoice && assignSelf == null; }
        boolean skipped() { return needsChoice && Boolean.FALSE.equals(assignSelf); }
    }

    static final class Plan {
        final String actorId;
        final boolean superAdmin;
        final List<Entry> entries;
        final List<String> errors, warnings;
        final int invalid, existing;
        private boolean consumed;
        Plan(String actorId, boolean superAdmin, List<Entry> entries, SubjectCsvParser.Result parsed,
             int existing, List<String> errors, List<String> warnings) {
            this.actorId = actorId; this.superAdmin = superAdmin;
            this.entries = Collections.unmodifiableList(entries);
            this.invalid = parsed.invalid; this.existing = existing;
            this.errors = Collections.unmodifiableList(errors);
            this.warnings = Collections.unmodifiableList(warnings);
        }
        synchronized Entry pendingChoice() {
            for (Entry entry : entries) if (entry.pending()) return entry;
            return null;
        }
        synchronized void choose(Entry entry, boolean assignSelf) {
            if (consumed || !entries.contains(entry) || !entry.pending())
                throw new IllegalStateException("Lựa chọn CSV không còn hợp lệ");
            entry.assignSelf = assignSelf;
        }
        synchronized int skipped() {
            int count = 0;
            for (Entry entry : entries) if (entry.skipped()) count++;
            return count;
        }
        synchronized int ready() { return entries.size() - skipped(); }
        synchronized void consume() {
            if (consumed || pendingChoice() != null)
                throw new IllegalStateException("Cần hoàn tất lựa chọn trước khi xác nhận CSV");
            consumed = true;
        }
    }

    static final class Result {
        int added, existing, failed, skipped;
        final List<String> errors = new ArrayList<>(), warnings = new ArrayList<>();
        String summary() {
            StringBuilder text = new StringBuilder("Thêm mới: ").append(added)
                    .append("\nĐã tồn tại, bỏ qua: ").append(existing)
                    .append("\nBỏ qua theo lựa chọn: ").append(skipped)
                    .append("\nKhông nhập được: ").append(failed);
            append(text, errors); append(text, warnings);
            return text.toString();
        }
        private static void append(StringBuilder text, List<String> messages) {
            for (int i = 0; i < Math.min(20, messages.size()); i++) text.append('\n').append(messages.get(i));
            if (messages.size() > 20) text.append("\nChỉ hiển thị tối đa 20 thông báo mỗi loại.");
        }
    }

    static Plan prepare(SubjectCsvParser.Result parsed, DatabaseHelper db, Permission permission) {
        synchronized (DatabaseWriteLock.class) {
            if (!permission.allowed() || !AccessPolicy.can(db, AccessPolicy.Action.SUBJECT_CREATE, null))
                throw new IllegalStateException(PERMISSION_CHANGED);
            String actor = db.getAdminIdByEmail(AccessPolicy.email());
            boolean isSuper = AccessPolicy.can(db, AccessPolicy.Action.ADMIN_MANAGE, null);
            if (actor == null) throw new IllegalStateException(PERMISSION_CHANGED);
            List<Entry> entries = new ArrayList<>();
            List<String> errors = new ArrayList<>(parsed.errors), warnings = new ArrayList<>();
            int existing = 0;
            for (SubjectCsvParser.Row row : parsed.rows) {
                if (!permission.allowed()) throw new IllegalStateException(PERMISSION_CHANGED);
                if (exists(db, row.id)) {
                    existing++; errors.add("Dòng " + row.line + ": Mã môn học đã tồn tại; không ghi đè");
                    continue;
                }
                // Preserve the legacy Admin prompt, including aliases that differ from the internal ID.
                boolean needsChoice = !isSuper && !row.instructor.isEmpty() && !row.instructor.equals(actor);
                String instructor = actor;
                if (isSuper && !row.instructor.isEmpty()) {
                    instructor = db.findAdminId(row.instructor);
                    if (instructor == null) warnings.add("Dòng " + row.line
                            + ": Không tìm thấy giảng viên; môn học sẽ chưa được phân công");
                }
                entries.add(new Entry(row, instructor, needsChoice));
            }
            return new Plan(actor, isSuper, entries, parsed, existing, errors, warnings);
        }
    }

    static Result save(Plan plan, DatabaseHelper db, Permission permission, Progress progress) {
        plan.consume();
        Result result = new Result();
        result.failed = plan.invalid; result.existing = plan.existing; result.skipped = plan.skipped();
        result.errors.addAll(plan.errors); result.warnings.addAll(plan.warnings);
        int processed = 0, total = plan.ready();
        for (Entry entry : plan.entries) {
            if (entry.skipped()) continue;
            synchronized (DatabaseWriteLock.class) {
                if (!allowed(plan, db, permission)) {
                    result.failed += total - processed; result.errors.add(PERMISSION_CHANGED); break;
                }
                try {
                    if (exists(db, entry.row.id)) {
                        result.existing++;
                        result.errors.add("Dòng " + entry.row.line + ": Mã môn học đã tồn tại; không ghi đè");
                    } else if (entry.instructorId != null
                            && !entry.instructorId.equals(db.findAdminId(entry.instructorId))) {
                        result.failed++;
                        result.errors.add("Dòng " + entry.row.line + ": Giảng viên đã thay đổi; cần xem trước lại");
                    } else if (db.createSubject(entry.row.id, entry.row.name,
                            entry.row.timeSlot.isEmpty() ? null : entry.row.timeSlot,
                            plan.actorId, entry.instructorId) != -1) {
                        result.added++;
                    } else {
                        result.failed++; result.errors.add("Dòng " + entry.row.line + ": Không thể lưu môn học");
                    }
                } catch (ScheduleConflictGuard.Conflict conflict) {
                    result.failed++; result.errors.add("Dòng " + entry.row.line + ": " + conflict.getMessage());
                } catch (RuntimeException failure) {
                    result.failed++; result.errors.add("Dòng " + entry.row.line + ": Không thể lưu môn học");
                }
            }
            progress.update(++processed, total);
        }
        return result;
    }

    private static boolean allowed(Plan plan, DatabaseHelper db, Permission permission) {
        return permission.allowed() && AccessPolicy.can(db, AccessPolicy.Action.SUBJECT_CREATE, null)
                && plan.superAdmin == AccessPolicy.can(db, AccessPolicy.Action.ADMIN_MANAGE, null)
                && Objects.equals(plan.actorId, db.getAdminIdByEmail(AccessPolicy.email()));
    }
    private static boolean exists(DatabaseHelper db, String id) {
        try (android.database.Cursor cursor = db.getSubjectById(id)) { return cursor.moveToFirst(); }
    }
}
