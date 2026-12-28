package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import java.util.*;

final class SmartScheduleRepository {
    private final Context context;
    private final ExistingStudentEnrollmentRepository guard;
    SmartScheduleRepository(Context context,Bundle identity) {
        this.context=context.getApplicationContext(); guard=new ExistingStudentEnrollmentRepository(context,null,identity);
    }
    boolean authorized() { return guard.sameIdentity() && AccessPolicy.can(DatabaseHelper.getInstance(context),AccessPolicy.Action.SUBJECT_LIST,null); }
    List<SmartSchedulePlanner.Occurrence> panel(long now,boolean full) {
        // Keep the just-ended class reachable from its review reminder; the Dashboard shows the nearest class of the coming week.
        return load(now-(full?10*SmartSchedulePlanner.MINUTE:0),8);
    }
    List<SmartSchedulePlanner.Occurrence> load(long now,int days) {
        synchronized(DatabaseWriteLock.class) {
            if(!authorized()) throw new SecurityException();
            List<SmartSchedulePlanner.Occurrence> rows=SmartSchedulePlanner.upcoming(courses(context,AccessPolicy.email()),now,days);
            if(!authorized()) throw new SecurityException();
            return rows;
        }
    }
    // Even Super Admin reminders use their own teaching assignment, never every teacher's timetable.
    static List<SmartSchedulePlanner.Course> courses(Context context,String email) {
        DatabaseHelper db=DatabaseHelper.getInstance(context);
        String role=db.getAdminRole(email);
        if(!"ADMIN".equals(role)&&!"SUPER_ADMIN".equals(role)) throw new SecurityException();
        List<SmartSchedulePlanner.Course> result=new ArrayList<>();
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT subject_id,subject_name,time_slot,semester_start_date,semester_end_date FROM subjects WHERE instructor_id=? ORDER BY subject_id",
                new String[]{db.getAdminIdByEmail(email)})) {
            while(c.moveToNext()) result.add(new SmartSchedulePlanner.Course(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4)));
        }
        return result;
    }
    /** {đã điểm danh trong ngày của buổi, sĩ số}; null nếu không được xem môn này. */
    int[] attendance(SmartSchedulePlanner.Occurrence row) {
        synchronized(DatabaseWriteLock.class) {
            DatabaseHelper db=DatabaseHelper.getInstance(context);
            if(!authorized()||!AccessPolicy.can(db,AccessPolicy.Action.ATTENDANCE,row.course.id)) return null;
            java.text.SimpleDateFormat key=new java.text.SimpleDateFormat("yyyyMMdd",Locale.ROOT);
            key.setTimeZone(SmartSchedulePlanner.ZONE);
            try(Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(DISTINCT s.student_id),COUNT(DISTINCT h.student_id) FROM enrollments e "
                    +"JOIN students s ON s.student_id=e.student_id AND s.deleted_at IS NULL "
                    +"LEFT JOIN checkin_history h ON h.student_id=e.student_id AND h.subject_id=e.subject_id AND "
                    +DatabaseHelper.sqlDateKey("h.checkin_date")+"=? WHERE e.subject_id=? AND e.enrollment_status='Enrolled'",new String[]{key.format(new Date(row.start)),row.course.id})) {
                return c.moveToFirst()?new int[]{c.getInt(1),c.getInt(0)}:null;
            }
        }
    }
    static android.content.Intent destination(Context context,String subject) {
        if(!AccessPolicy.can(DatabaseHelper.getInstance(context),AccessPolicy.Action.ATTENDANCE,subject)) throw new SecurityException();
        return new android.content.Intent(context,StudentListActivity.class).putExtra("subject_id",subject).putExtra("USER_EMAIL",AccessPolicy.email());
    }
}
