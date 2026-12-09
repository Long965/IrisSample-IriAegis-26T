package com.iritech.irissample;

/** Small read-only action contract. Never accepts class names, URLs, SQL or permission claims. */
final class AssistantPlan {
    String action;
    String query;

    boolean valid(boolean student) {
        if (action == null || query == null || query.length() > 100) return false;
        for (int i = 0; i < query.length(); i++) if (Character.isISOControl(query.charAt(i))) return false;
        if (!"COURSES".equals(action) && !"STUDENTS".equals(action) && !query.isEmpty()) return false;
        switch (action) {
            case "PROFILE": case "COURSES": case "EXPORT_HELP": case "CLARIFY":
                return true;
            case "STUDENTS": return !student;
            case "HISTORY": case "RESULTS": return student;
            default: return false;
        }
    }
}
