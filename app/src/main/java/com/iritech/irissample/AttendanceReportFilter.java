package com.iritech.irissample;

import android.content.*;
import android.database.Cursor;

/** Validates explicit navigation arguments; role and membership never come from the assistant. */
final class AttendanceReportFilter {
    static String date(String value){return value==null||value.trim().isEmpty()?null:AttendancePdfSnapshot.date(value.trim());}
    static void dates(String from,String to){if(from!=null&&to!=null&&from.compareTo(to)>0)throw new IllegalArgumentException("Reversed report dates");}
    static String student(Intent intent){
        String value=intent.getStringExtra("assistant_student");
        if(value!=null&&(value.trim().isEmpty()||value.length()>255||value.matches("(?s).*[\\p{Cntrl}].*")))throw new IllegalArgumentException();
        return value;
    }
    static void requireStudent(Context context,String course,String student){
        if(student==null)return;
        DatabaseHelper db=DatabaseHelper.getInstance(context);
        if(!AccessPolicy.can(db,AccessPolicy.Action.ATTENDANCE,course))throw new SecurityException();
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT 1 FROM enrollments e JOIN students s ON s.student_id=e.student_id WHERE e.subject_id=? AND e.student_id=? AND s.deleted_at IS NULL",new String[]{course,student})){
            if(!c.moveToFirst())throw new SecurityException("Student no longer enrolled");
        }
    }
}
