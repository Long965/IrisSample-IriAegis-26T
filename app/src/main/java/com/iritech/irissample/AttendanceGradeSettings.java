package com.iritech.irissample;

import android.content.*;
import android.os.Bundle;
import java.nio.charset.StandardCharsets;

/** Course and signed-in server/account/mode-scoped advisory preferences. No server grade writes. */
final class AttendanceGradeSettings {
    private static String key(Context context,String subject){
        Bundle b=ExistingStudentEnrollmentRepository.identity(context);
        return AttendancePdfSnapshot.sha256((b.getString("email")+"\n"+b.getString("server")+"\n"+b.getString("account")+"\n"+b.getBoolean("serverMode")+"\n"+subject).getBytes(StandardCharsets.UTF_8));
    }
    static AttendanceGradePolicy load(Context context,String subject){
        SharedPreferences p=context.getSharedPreferences("attendance_advisory_grades",Context.MODE_PRIVATE);String k=key(context,subject);
        try{return new AttendanceGradePolicy(Double.parseDouble(p.getString(k+"o","1")),Double.parseDouble(p.getString(k+"l",".75")),
                Double.parseDouble(p.getString(k+"e",".5")),Double.parseDouble(p.getString(k+"a","0")));}
        catch(IllegalArgumentException e){return AttendanceGradePolicy.defaults();}
    }
    static void save(Context context,String subject,AttendanceGradePolicy policy){
        String k=key(context,subject);
        context.getSharedPreferences("attendance_advisory_grades",Context.MODE_PRIVATE).edit()
                .putString(k+"o",Double.toString(policy.onTime)).putString(k+"l",Double.toString(policy.late))
                .putString(k+"e",Double.toString(policy.excused)).putString(k+"a",Double.toString(policy.absent)).apply();
    }
}
