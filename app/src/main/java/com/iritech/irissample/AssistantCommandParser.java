package com.iritech.irissample;

import java.util.regex.*;

/** Bounded grammar for new destinations. Returns null for the existing statistical classifier. */
final class AssistantCommandParser {
    static AssistantPlan parse(String text, boolean student) {
        String value=SmartSearchEngine.normalize(text);
        value=value.replaceFirst("^(?:cho toi |giup toi |toi muon )", "");
        Matcher action=Pattern.compile("^(?:xem |mo )?(phan tich chuyen can|diem chuyen can|chuyen can|bao cao pdf|xuat pdf|xuat bao cao pdf|lich hoc|lich day|lich su diem danh)(?: (.*))?$").matcher(value);
        if(!action.matches())return null;
        String kind=action.group(1), rest=action.group(2)==null?"":action.group(2);
        if(student || "lich su diem danh".equals(kind)&&rest.isEmpty())return null;
        AssistantPlan plan=new AssistantPlan();plan.query="";
        plan.action=kind.contains("pdf")?"PDF":kind.startsWith("lich hoc")||kind.equals("lich day")?"SCHEDULE"
                :kind.equals("lich su diem danh")?"REPORT":"INSIGHTS";
        Matcher time=Pattern.compile("(?:^| )(hom nay|tuan nay|thang nay)$").matcher(rest);
        if(time.find()) {
            String label=time.group(1);plan.time=label.equals("hom nay")?"TODAY":label.equals("tuan nay")?"WEEK":"MONTH";
            rest=rest.substring(0,time.start()).trim();
        }
        if("SCHEDULE".equals(plan.action)) {
            // Schedule has its own current/eight-day projection; never silently ignore a requested period.
            if(!rest.isEmpty()||!plan.time.isEmpty())return clarify();
            return plan;
        }
        if(!rest.isEmpty()) {
            Matcher slots=Pattern.compile("^(?:mon hoc |mon |lop hoc )(.+?)(?: sinh vien (.+))?$").matcher(rest);
            Matcher reverse=Pattern.compile("^sinh vien (.+?) (?:mon hoc|mon|lop hoc) (.+)$").matcher(rest);
            if(slots.matches()){plan.query=slots.group(1);plan.studentQuery=slots.group(2)==null?"":slots.group(2);}
            else if(reverse.matches()){plan.studentQuery=reverse.group(1);plan.query=reverse.group(2);}
            else return clarify();
        }
        return plan.valid(false)?plan:clarify();
    }
    private static AssistantPlan clarify(){AssistantPlan p=new AssistantPlan();p.action="CLARIFY";p.query="";return p;}
}
