package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.IOException;
import java.util.*;

/** Reads existing Local daily history or the existing online course session report. No new API. */
final class AttendancePdfRepository {
    private final Context context;
    final String subject;
    private final Bundle captured;
    private final ExistingStudentEnrollmentRepository identity;
    private final AttendanceSessionRepository online;
    private final boolean server;
    private String restrictedStudent;
    void restrictStudent(String student){require();AttendanceReportFilter.requireStudent(context,subject,student);restrictedStudent=student;}
    AttendancePdfRepository(Context context,String subject,Bundle identity){this(context,subject,identity,null);}
    AttendancePdfRepository(Context context,String subject,Bundle identity,okhttp3.Interceptor transport){
        this.context=context.getApplicationContext();this.subject=subject;this.captured=new Bundle(identity);
        this.identity=new ExistingStudentEnrollmentRepository(this.context,subject,identity);
        server=identity.getBoolean("serverMode");online=server?new AttendanceSessionRepository(context,subject,identity,transport):null;
    }
    boolean authorized(){
        if(subject==null||subject.trim().isEmpty()||!identity.sameIdentity()
                ||!AccessPolicy.can(DatabaseHelper.getInstance(context),AccessPolicy.Action.ATTENDANCE,subject))return false;
        try{AttendanceReportFilter.requireStudent(context,subject,restrictedStudent);}catch(SecurityException error){return false;}
        try(Cursor c=DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery("SELECT 1 FROM subjects WHERE subject_id=?",new String[]{subject})){
            return c.moveToFirst()&&(!server||online.authorized());
        }
    }
    void require(){if(!authorized()||Thread.currentThread().isInterrupted())throw new SecurityException("Report identity changed");}
    String registryScope(){
        return AttendancePdfSnapshot.sha256((captured.getString("email")+"\n"+captured.getString("server")+"\n"
                +captured.getString("account")+"\n"+server+"\n"+subject).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    String[] course(){
        synchronized(DatabaseWriteLock.class){require();
            try(Cursor c=DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT subject_name,semester_start_date,semester_end_date FROM subjects WHERE subject_id=?",new String[]{subject})){
                if(!c.moveToFirst())throw new SecurityException();return new String[]{c.getString(0),iso(c.getString(1)),iso(c.getString(2))};
            }
        }
    }
    private static String iso(String value){
        if(value==null)return null;
        String key=DatabaseHelper.dateKey(value);
        if(key==null||key.length()!=8)return null;
        try{return AttendancePdfSnapshot.date(key.substring(0,4)+"-"+key.substring(4,6)+"-"+key.substring(6,8));}catch(IllegalArgumentException e){return null;}
    }
    AttendancePdfSnapshot load(String school,String period,String from,String to,double threshold)throws IOException{
        return load(school,period,from,to,threshold,AttendanceGradeSettings.load(context,subject),null);
    }
    AttendancePdfSnapshot load(String school,String period,String from,String to,double threshold,AttendanceGradePolicy policy,String student)throws IOException{
        from=AttendancePdfSnapshot.date(from);to=AttendancePdfSnapshot.date(to);
        if(from!=null&&to!=null&&from.compareTo(to)>0)throw new IllegalArgumentException("Reversed dates");
        require();AttendanceReportFilter.requireStudent(context,subject,student);
        List<AttendancePdfSnapshot.Row> rows=server?server(from,to):local(from,to);
        if(student!=null){List<AttendancePdfSnapshot.Row> filtered=new ArrayList<>();for(var row:rows)if(student.equals(row.id))filtered.add(row);rows=filtered;}
        String actor=server?captured.getString("account"):DatabaseHelper.getInstance(context).getAdminIdByEmail(captured.getString("email"));
        require();AttendanceReportFilter.requireStudent(context,subject,student);
        return new AttendancePdfSnapshot(UUID.randomUUID().toString(),subject,course()[0],school,period,from,to,actor,
                server?AttendancePdfSnapshot.Source.SERVER_SESSIONS:AttendancePdfSnapshot.Source.LOCAL_DAILY,System.currentTimeMillis(),threshold,rows,policy);
    }
    private List<AttendancePdfSnapshot.Row> local(String from,String to){
        synchronized(DatabaseWriteLock.class){require();
            var db=DatabaseHelper.getInstance(context).getReadableDatabase();db.beginTransaction();
            try{
                Map<String,String> names=new LinkedHashMap<>();
                try(Cursor c=db.rawQuery("SELECT s.student_id,s.full_name FROM students s JOIN enrollments e ON s.student_id=e.student_id "
                        +"WHERE e.subject_id=? AND s.deleted_at IS NULL ORDER BY s.student_id",new String[]{subject})){
                    while(c.moveToNext()){if(names.size()>=2000)throw new IllegalArgumentException("Report too large");names.put(c.getString(0),c.getString(1));}
                }
                Set<String> days=new HashSet<>();Map<String,Set<String>> present=new HashMap<>();int scanned=0;
                try(Cursor c=db.rawQuery("SELECT student_id,checkin_date FROM checkin_history WHERE subject_id=?",new String[]{subject})){
                    while(c.moveToNext()){
                        if(++scanned>100000)throw new IllegalArgumentException("Report too large");
                        String day=iso(c.getString(1));if(day==null||(from!=null&&day.compareTo(from)<0)||(to!=null&&day.compareTo(to)>0))continue;
                        days.add(day);String student=c.getString(0);
                        if(names.containsKey(student)){Set<String> set=present.get(student);if(set==null){set=new HashSet<>();present.put(student,set);}set.add(day);}
                    }
                }
                List<AttendancePdfSnapshot.Row> result=new ArrayList<>();for(var entry:names.entrySet()){
                    int count=present.containsKey(entry.getKey())?present.get(entry.getKey()).size():0;
                    result.add(new AttendancePdfSnapshot.Row(entry.getKey(),entry.getValue(),days.size(),count,0,0,days.size()-count));
                }
                require();db.setTransactionSuccessful();return result;
            }finally{db.endTransaction();}
        }
    }
    private List<AttendancePdfSnapshot.Row> server(String from,String to)throws IOException{
        List<AttendancePdfSnapshot.Row> result=new ArrayList<>();Set<String> ids=new HashSet<>();int total=-1,opened=-1;
        for(int page=1;page<=100;page++){
            require();retrofit2.Response<AttendanceSessionRepository.Report> response=online.report(page,from,to).execute();
            try{
                require();if(!response.isSuccessful()||response.body()==null)throw new IOException("Report unavailable");
                var report=response.body();report.validate(subject,page,from,to);
                if(total<0){total=report.total;opened=report.opened_sessions;}
                if(total>2000||total!=report.total||opened!=report.opened_sessions)throw new IOException("Report changed");
                for(var row:report.students){if(!ids.add(row.student_id))throw new IOException("Repeated report page");
                    result.add(new AttendancePdfSnapshot.Row(row.student_id,"",row.eligible_sessions,row.counts.get("ON_TIME"),row.counts.get("LATE"),
                            row.counts.get("ABSENT"),row.counts.get("EXCUSED"),row.counts.get("UNRECORDED")));}
                if(result.size()>total)throw new IOException("Invalid report length");
                if(result.size()==total)return result;
                if(report.students.isEmpty())throw new IOException("Incomplete report");
            }finally{if(response.errorBody()!=null)response.errorBody().close();}
        }
        throw new IOException("Report page limit");
    }
}
