package com.iritech.irissample;

/** Small read-only action contract. Never accepts class names, URLs, SQL or permission claims. */
final class AssistantPlan {
    String action;
    String query;
    String studentQuery = "";
    String time = "";

    boolean valid(boolean student) {
        if (action == null || query == null || query.length() > 100) return false;
        for (int i = 0; i < query.length(); i++) if (Character.isISOControl(query.charAt(i))) return false;
        if(studentQuery==null||time==null||studentQuery.length()>100)return false;
        for(int i=0;i<studentQuery.length();i++)if(Character.isISOControl(studentQuery.charAt(i)))return false;
        boolean report="INSIGHTS".equals(action)||"PDF".equals(action)||"REPORT".equals(action);
        if(!time.isEmpty()&&(!report||!(time.equals("TODAY")||time.equals("WEEK")||time.equals("MONTH"))))return false;
        if(!studentQuery.isEmpty()&&!report)return false;
        if (!report && !"COURSES".equals(action) && !"STUDENTS".equals(action) && !query.isEmpty()) return false;
        switch (action) {
            case "PROFILE": case "COURSES": case "EXPORT_HELP": case "CLARIFY":
                return true;
            case "STUDENTS": return !student;
            case "INSIGHTS": case "PDF": case "SCHEDULE": case "REPORT": return !student;
            case "HISTORY": case "RESULTS": return student;
            default: return false;
        }
    }
}
