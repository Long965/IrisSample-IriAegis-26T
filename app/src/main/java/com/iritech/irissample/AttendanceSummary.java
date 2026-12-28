package com.iritech.irissample;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mỗi ngày có lượt quét là một buổi, cộng các ca do giảng viên xác nhận, trừ các buổi giảng viên
 * đánh dấu là quét nhầm. Buổi vắng có phép vẫn nằm trong tổng số buổi nhưng không tính là vắng.
 */
final class AttendanceSummary {
    /** Vắng quá mức này (phần trăm) là mức đỏ. */
    static final int DANGER_PERCENT = 20;
    /** Vắng từ mức này đến hết mức đỏ là mức vàng (sắp quá). */
    static final int WARNING_PERCENT = 15;

    enum Level { OK, WARNING, DANGER }

    static final class Row {
        final String studentId;
        final String fullName;
        final String email;
        final Map<String, String> firstTimes = new HashMap<>();
        String joined;
        boolean eligible(String label) {
            return joined == null || DatabaseHelper.dateKey(label.substring(0, 10)).compareTo(joined) >= 0;
        }
        final int attended;
        final int total;
        /** Các buổi vắng không phép (dd/MM/yyyy), cũ trước. */
        final List<String> absentDays;
        /** Các buổi vắng có phép (dd/MM/yyyy) và lý do, cũ trước. */
        final Map<String, String> excusedDays;

        Row(String studentId, String fullName, String email, int attended, int total,
            List<String> absentDays, Map<String, String> excusedDays) {
            this.absentDays = absentDays;
            this.excusedDays = excusedDays;
            this.studentId = studentId;
            this.fullName = fullName;
            this.email = email;
            this.attended = attended;
            this.total = total;
        }

        int absent() {
            return total - attended - excused();
        }

        int excused() {
            return excusedDays.size();
        }

        int absentPercent() {
            return total == 0 ? 0 : Math.round(absent() * 100f / total);
        }

        /** "Vắng 3 buổi (1 có phép) • 13%": số buổi gồm cả có phép, phần trăm chỉ tính không phép. */
        String absenceText() {
            int missed = absent() + excused();
            if (missed == 0) return "Chưa vắng buổi nào";
            return "Vắng " + missed + " buổi" + (excused() == 0 ? "" : " (" + excused() + " có phép)")
                    + " • " + absentPercent() + "%";
        }

        /** Số buổi còn được vắng trước khi vượt mức đỏ, theo tổng số buổi cả kì; âm là đã vượt. */
        int absencesLeft(int plannedSessions) {
            return plannedSessions * DANGER_PERCENT / 100 - absent();
        }

        /** So sánh bằng số nguyên để tỉ lệ làm tròn không đổi mức cảnh báo. */
        Level level() {
            if (absent() * 100 > DANGER_PERCENT * total) return Level.DANGER;
            if (absent() > 0 && absent() * 100 >= WARNING_PERCENT * total) return Level.WARNING;
            return Level.OK;
        }
    }

    final int totalSessions;
    /** Vắng nhiều nhất đứng đầu, cùng số buổi vắng thì theo họ tên. */
    final List<Row> rows;
    /** Mọi buổi được tính (dd/MM/yyyy), cũ trước. */
    final List<String> sessionDays;
    /** Các ngày có quét nhưng đã bị loại (dd/MM/yyyy), cũ trước. */
    final List<String> ignoredDays;

    private AttendanceSummary(List<String> sessionDays, List<String> ignoredDays, List<Row> rows) {
        this.totalSessions = sessionDays.size();
        this.sessionDays = sessionDays;
        this.ignoredDays = ignoredDays;
        this.rows = rows;
    }

    /** Tên môn để hiển thị; môn không còn thì trả về mã. */
    static String subjectName(DatabaseHelper helper, String subjectId) {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                "SELECT subject_name FROM subjects WHERE subject_id=?", new String[]{subjectId})) {
            return cursor.moveToFirst() && cursor.getString(0) != null ? cursor.getString(0) : subjectId;
        }
    }

    Row row(String studentId) {
        for (Row row : rows) if (row.studentId.equals(studentId)) return row;
        return null;
    }

    /** startDate/endDate (dd/MM/yyyy hoặc yyyy-MM-dd) giới hạn theo kì; thiếu một bên thì lấy tất cả. */
    static AttendanceSummary load(SQLiteDatabase db, String subjectId, String startDate, String endDate) {
        String start = startDate == null || endDate == null ? null : DatabaseHelper.dateKey(startDate);
        String end = start == null ? null : DatabaseHelper.dateKey(endDate);

        Set<String> ignored = AttendanceAdjustments.ignoredDays(db, subjectId);
        Map<String, Map<String, String>> excused = AttendanceAdjustments.excused(db, subjectId);
        Set<String> ignoredHere = new HashSet<>();
        Set<String> sessions = new HashSet<>();
        Map<String, String> joined = new HashMap<>();
        try (Cursor c = db.rawQuery("SELECT student_id,day FROM local_join_dates WHERE subject_id=?", new String[]{subjectId})) {
            while (c.moveToNext()) joined.put(c.getString(0), c.getString(1));
        }
        ShiftClock shifts = new ShiftClock(db, subjectId);
        try (Cursor c = db.rawQuery("SELECT day FROM local_class_sessions WHERE subject_id=?", new String[]{subjectId})) {
            while (c.moveToNext()) {
                String slot = c.getString(0);
                String date = slot.substring(0, 8);
                if (start != null && (date.compareTo(start) < 0 || date.compareTo(end) > 0)) continue;
                if (ignored.contains(slot)) ignoredHere.add(slot);
                else sessions.add(slot);
            }
        }
        Map<String, Map<String, String>> daysByStudent = new HashMap<>();
        try (Cursor cursor = db.rawQuery("SELECT student_id, " + DatabaseHelper.sqlDateKey("checkin_date")
                + ",checkin_time FROM checkin_history WHERE subject_id=?", new String[]{subjectId})) {
            while (cursor.moveToNext()) {
                String day = cursor.getString(1);
                if (day == null || !day.matches("[0-9]{8}")) continue;
                if (start != null && (day.compareTo(start) < 0 || day.compareTo(end) > 0)) continue;
                String time = cursor.getString(2);
                if (time == null) time = "";
                String date = day;
                day = shifts.slot(date, time);
                if (ignored.contains(day)) {
                    ignoredHere.add(day);
                    continue;
                }
                sessions.add(day);
                Map<String, String> days = daysByStudent.get(cursor.getString(0));
                if (days == null) daysByStudent.put(cursor.getString(0), days = new HashMap<>());
                if (!days.containsKey(day) || shifts.rank(date, time).compareTo(shifts.rank(date, days.get(day))) < 0) days.put(day, time);
            }
        }

        List<String> ordered = new ArrayList<>(sessions);
        java.util.Comparator<String> chronological = (a, b) -> {
            String left = a.length() == 8 ? a : shifts.rank(a.substring(0, 8), a.substring(9));
            String right = b.length() == 8 ? b : shifts.rank(b.substring(0, 8), b.substring(9));
            return left.compareTo(right);
        };
        Collections.sort(ordered, chronological);
        List<String> excluded = new ArrayList<>(ignoredHere);
        Collections.sort(excluded, chronological);
        List<Row> rows = new ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT s.student_id, s.full_name, s.email FROM enrollments e "
                + "JOIN students s ON s.student_id = e.student_id WHERE e.subject_id=? AND e.enrollment_status='Enrolled' AND s.deleted_at IS NULL",
                new String[]{subjectId})) {
            while (cursor.moveToNext()) {
                Map<String, String> days = daysByStudent.get(cursor.getString(0));
                String since = joined.get(cursor.getString(0));
                Map<String, String> attended = new HashMap<>();
                Map<String, String> reasons = excused.get(cursor.getString(0));
                List<String> missed = new ArrayList<>();
                Map<String, String> allowed = new java.util.LinkedHashMap<>();
                for (String day : ordered) {
                    if (since != null && day.compareTo(since) < 0) continue;
                    if (days != null && days.containsKey(day)) {
                        attended.put(day, days.get(day));
                        continue;
                    }
                    if (reasons != null && reasons.containsKey(day)) allowed.put(display(day), reasons.get(day));
                    else missed.add(display(day));
                }
                Row row = new Row(cursor.getString(0), text(cursor.getString(1)), text(cursor.getString(2)),
                        attended.size(), attended.size() + missed.size() + allowed.size(), missed, allowed);
                row.firstTimes.putAll(attended);
                row.joined = since;
                rows.add(row);
            }
        }
        Collections.sort(rows, (a, b) -> a.absent() != b.absent()
                ? Integer.compare(b.absent(), a.absent()) : a.fullName.compareToIgnoreCase(b.fullName));
        return new AttendanceSummary(displayAll(ordered), displayAll(excluded), rows);
    }

    /** Tổng hợp theo đúng học kì của môn. */
    static AttendanceSummary of(DatabaseHelper helper, String subjectId) {
        String[] range = helper.getSubjectSemesterRange(subjectId);
        return load(helper.getReadableDatabase(), subjectId,
                range == null ? null : range[0], range == null ? null : range[1]);
    }

    private static List<String> displayAll(java.util.Collection<String> keys) {
        List<String> result = new ArrayList<>();
        for (String key : keys) result.add(display(key));
        return result;
    }

    /** Khóa yyyyMMdd về dd/MM/yyyy. */
    private static String display(String key) {
        return key.length() < 8 ? key
                : key.substring(6, 8) + "/" + key.substring(4, 6) + "/" + key.substring(0, 4) + key.substring(8);
    }

    /** Ví dụ "2 quá 20% · 1 sắp quá"; rỗng khi không ai bị cảnh báo. */
    String warningText() {
        int danger = count(Level.DANGER);
        int warning = count(Level.WARNING);
        String text = danger > 0 ? danger + " quá " + DANGER_PERCENT + "%" : "";
        if (warning > 0) text += (text.isEmpty() ? "" : " · ") + warning + " sắp quá";
        return text;
    }

    int count(Level level) {
        int count = 0;
        for (Row row : rows) if (row.level() == level) count++;
        return count;
    }

    static String label(Level level) {
        if (level == Level.DANGER) return "Quá " + DANGER_PERCENT + "%";
        return level == Level.WARNING ? "Sắp quá" : "";
    }

    /** CSV dấu chấm phẩy, có BOM để Excel đọc đúng tiếng Việt. */
    String toCsv(String subjectId, String subjectName) {
        StringBuilder csv = new StringBuilder("\uFEFF");
        line(csv, "DANH SÁCH CHUYÊN CẦN");
        line(csv, "Mã môn học: " + subjectId);
        line(csv, "Tên môn học: " + text(subjectName));
        line(csv, "Số buổi đã điểm danh: " + totalSessions);
        line(csv, "");
        line(csv, "Mã Sinh Viên", "Họ Tên", "Email", "Số buổi có mặt", "Số buổi vắng",
                "Số buổi có phép", "Tổng số buổi", "Tỉ lệ vắng", "Cảnh báo");
        for (Row row : rows) {
            line(csv, row.studentId, row.fullName, row.email, String.valueOf(row.attended),
                    String.valueOf(row.absent()), String.valueOf(row.excused()), String.valueOf(row.total),
                    row.absentPercent() + "%", label(row.level()));
        }
        return csv.toString();
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    private static void line(StringBuilder csv, String... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) csv.append(';');
            String value = fields[i];
            // Ô bắt đầu bằng các ký tự này bị Excel hiểu là công thức.
            if (!value.isEmpty() && "=+-@".indexOf(value.charAt(0)) >= 0) value = "'" + value;
            if (value.indexOf(';') >= 0 || value.indexOf('"') >= 0
                    || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                value = "\"" + value.replace("\"", "\"\"") + "\"";
            }
            csv.append(value);
        }
        csv.append("\r\n");
    }
}
