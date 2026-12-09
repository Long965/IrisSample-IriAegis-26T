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
        // Keep the just-ended class reachable from its review reminder; include next-day starts on Dashboard.
        return load(now-(full?10*SmartSchedulePlanner.MINUTE:0),full?8:2);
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
    static android.content.Intent destination(Context context,String subject) {
        if(!AccessPolicy.can(DatabaseHelper.getInstance(context),AccessPolicy.Action.ATTENDANCE,subject)) throw new SecurityException();
        if(new com.iritech.irissample.sync.data.AndroidSyncPrefs(context).isServerMode()) return AttendanceSessionActivity.intent(context,subject);
        return new android.content.Intent(context,StudentListActivity.class).putExtra("subject_id",subject).putExtra("USER_EMAIL",AccessPolicy.email());
    }
}
