package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;

/** Explicit allowlisted destinations. Caller resolves authorized IDs and rechecks on tap. */
final class AssistantDestination {
    static Intent intent(Context context,AssistantPlan plan,String course,String student,long now){
        if(!plan.valid(false))throw new IllegalArgumentException();
        if("SCHEDULE".equals(plan.action))return SmartScheduleActivity.intent(context);
        Intent intent;
        switch(plan.action){
            case "INSIGHTS":intent=AttendanceInsightsActivity.intent(context,course);break;
            case "PDF":intent=AttendancePdfActivity.intent(context,course);break;
            case "REPORT":intent=AttendanceSessionActivity.reportIntent(context,course);break;
            default:throw new IllegalArgumentException();
        }
        AssistantTimeRange range=AssistantTimeRange.resolve(plan.time,now);
        return intent.putExtra("assistant_from",range.from).putExtra("assistant_to",range.to)
                .putExtra("assistant_student",student);
    }
}
