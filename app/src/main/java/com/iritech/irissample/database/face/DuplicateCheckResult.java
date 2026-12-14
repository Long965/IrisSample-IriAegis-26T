package com.iritech.irissample.database.face;

public class DuplicateCheckResult {
    private final boolean isDuplicate;
    private final String matchedEntityId;
    private final String matchedName;
    private final double similarity;
    private boolean lecturer;

    public static DuplicateCheckResult lecturerDuplicate(String entityId, String name, double similarity) {
        DuplicateCheckResult result = duplicate(entityId, name, similarity);
        result.lecturer = true;
        return result;
    }

    private boolean student;

    public static DuplicateCheckResult studentDuplicate(String entityId, String name, double similarity) {
        DuplicateCheckResult result = duplicate(entityId, name, similarity);
        result.student = true;
        return result;
    }

    /** Warning for the person registering; see UserErrorMessages for the accepted wording. */
    public String getMessage() {
        if (student) return "Khuôn mặt trùng với sinh viên " + matchedName + ". Không thể đăng ký cho giảng viên.";
        return lecturer
                ? "Khuôn mặt trùng với giảng viên " + matchedName + ". Không thể đăng ký cho sinh viên."
                : "Khuôn mặt đã tồn tại: " + matchedEntityId;
    }

    public DuplicateCheckResult(boolean isDuplicate, String matchedEntityId, String matchedName, double similarity) {
        this.isDuplicate = isDuplicate;
        this.matchedEntityId = matchedEntityId;
        this.matchedName = matchedName;
        this.similarity = similarity;
    }

    public static DuplicateCheckResult noDuplicate() {
        return new DuplicateCheckResult(false, null, null, 0.0);
    }

    public static DuplicateCheckResult duplicate(String entityId, String name, double similarity) {
        return new DuplicateCheckResult(true, entityId, name, similarity);
    }

    public boolean isDuplicate() {
        return isDuplicate;
    }

    public String getMatchedEntityId() {
        return matchedEntityId;
    }

    public String getMatchedName() {
        return matchedName;
    }

    public double getSimilarity() {
        return similarity;
    }
}
