package com.iritech.irissample;

import java.text.SimpleDateFormat;
import java.util.*;

/** Relative calendar dates are resolved once at confirmation; online reports label their UTC semantics. */
final class AssistantTimeRange {
    final String from, to;
    private AssistantTimeRange(String from, String to) { this.from=from; this.to=to; }
    static AssistantTimeRange resolve(String term, long now) {
        if (term == null || term.isEmpty()) return new AssistantTimeRange(null,null);
        Calendar start=Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"),Locale.ROOT);
        start.setTimeInMillis(now);
        Calendar end=(Calendar)start.clone();
        switch(term) {
            case "TODAY": break;
            case "WEEK":
                start.add(Calendar.DAY_OF_MONTH,-(start.get(Calendar.DAY_OF_WEEK)+5)%7);
                end=(Calendar)start.clone();end.add(Calendar.DAY_OF_MONTH,6);break;
            case "MONTH":
                start.set(Calendar.DAY_OF_MONTH,1);end=(Calendar)start.clone();
                end.set(Calendar.DAY_OF_MONTH,end.getActualMaximum(Calendar.DAY_OF_MONTH));break;
            default: throw new IllegalArgumentException("Unsupported relative period");
        }
        SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);
        format.setTimeZone(start.getTimeZone());
        return new AssistantTimeRange(format.format(start.getTime()),format.format(end.getTime()));
    }
}
