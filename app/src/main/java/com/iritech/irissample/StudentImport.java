package com.iritech.irissample;

import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.FaceRepository;

/** Both entry points use identical partial-import accounting and sanitized diagnostics. */
final class StudentImport {
    interface Permission { boolean allowed(); }
    interface Progress { void update(int completed, int total); }
    static final class Result {
        int added, existing, enrolled, failed;
        final java.util.List<String> errors = new java.util.ArrayList<>();
        String summary() {
            StringBuilder summary = new StringBuilder("Thêm mới: " + added + ", đã tồn tại: " + existing + ", dòng lỗi: " + failed);
            summary.append("\nSinh viên có sẵn được thêm vào môn: ").append(enrolled);
            for (String error : errors) summary.append('\n').append(error);
            return summary.toString();
        }
    }
    static Result save(StudentCsvParser.Result parsed, FaceRepository repo, String subject, Permission permission) {
        return save(parsed, repo, subject, permission, (completed, total) -> {});
    }
    static Result save(StudentCsvParser.Result parsed, FaceRepository repo, String subject,
                       Permission permission, Progress progress) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            // Validate the entire batch before the first write, including direct callers.
            for (StudentEntity student : parsed.students) {
                StudentCsvReader.requireUncorrupted(student.studentId, student.fullName, student.email,
                        student.phone, student.photoPath, student.checkinPassword, student.uuid);
            }
            Result result = new Result();
            result.failed = parsed.skipped;
            result.errors.addAll(parsed.errors);
            for (int i = 0; i < parsed.students.size(); i++) {
                StudentEntity student = parsed.students.get(i);
                int line = parsed.lineNumbers.get(i);
                if (!permission.allowed()) {
                    result.failed++;
                    result.errors.add("Dòng " + line + ": Không có quyền import");
                    progress.update(i + 1, parsed.students.size());
                    continue;
                }
                try {
                    if (subject == null || subject.isEmpty()) {
                        if (repo.insertStudentWithoutFace(student)) result.added++; else result.existing++;
                    } else if (repo.students().getById(student.studentId) != null) {
                        if (repo.students().enrollExisting(student.studentId, subject)) result.enrolled++;
                        result.existing++;
                    } else {
                        repo.saveStudentWithPassword(student, subject, false, false);
                        result.added++;
                    }
                } catch (ScheduleConflictGuard.Conflict conflict) {
                    result.failed++;
                    result.errors.add("Dòng " + line + ": " + conflict.getMessage());
                } catch (RuntimeException failed) {
                    result.failed++;
                    result.errors.add("Dòng " + line + ": Không thể lưu bản ghi");
                }
                progress.update(i + 1, parsed.students.size());
            }
            return result;
        }
    }
}
