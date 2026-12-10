package com.iritech.irissample;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.*;
import java.util.*;

/** Immutable report input. Canonical data digest is separate from the final PDF byte digest. */
final class AttendancePdfSnapshot {
    enum Source { LOCAL_DAILY, SERVER_SESSIONS }
    static final class Row {
        final String id, name;
        final int eligible, present, absent, excused, unrecorded;
        final int onTime,late;
        Row(String id, String name, int eligible, int present, int absent, int excused, int unrecorded) {
            this(id,name,eligible,present,absent,excused,unrecorded,-1,-1);
        }
        Row(String id,String name,int eligible,int onTime,int late,int absent,int excused,int unrecorded){
            this(id,name,eligible,onTime+late,absent,excused,unrecorded,onTime,late);
        }
        private Row(String id,String name,int eligible,int present,int absent,int excused,int unrecorded,int onTime,int late){
            this.id=text(id,255,false);this.name=text(name,255,true);
            if(eligible<0||present<0||absent<0||excused<0||unrecorded<0
                    ||(long)present+absent+excused+unrecorded!=eligible)throw new IllegalArgumentException("Invalid report counts");
            this.eligible=eligible;this.present=present;this.absent=absent;this.excused=excused;this.unrecorded=unrecorded;
            if((onTime!=-1||late!=-1)&&(onTime<0||late<0||(long)onTime+late!=present))throw new IllegalArgumentException("Invalid status breakdown");
            this.onTime=onTime;this.late=late;
        }
        Double percent(){return eligible==0?null:100d*present/eligible;}
        Double grade(AttendanceGradePolicy policy){return onTime<0?null:policy.score(onTime,late,excused,absent);}
    }
    final String id, subject, subjectName, school, period, from, to, actor;
    final Source source;
    final long created;
    final double threshold;
    final AttendanceGradePolicy gradePolicy;
    final List<Row> rows;
    AttendancePdfSnapshot(String id,String subject,String subjectName,String school,String period,String from,String to,
                          String actor,Source source,long created,double threshold,List<Row> rows){
        this(id,subject,subjectName,school,period,from,to,actor,source,created,threshold,rows,AttendanceGradePolicy.defaults());
    }
    AttendancePdfSnapshot(String id,String subject,String subjectName,String school,String period,String from,String to,
                          String actor,Source source,long created,double threshold,List<Row> rows,AttendanceGradePolicy policy){
        this.id=UUID.fromString(id).toString();this.subject=text(subject,255,false);this.subjectName=text(subjectName,255,true);
        this.school=text(school,100,true);this.period=text(period,100,true);this.actor=text(actor,255,false);
        this.from=date(from);this.to=date(to);
        if(this.from!=null&&this.to!=null&&this.from.compareTo(this.to)>0)throw new IllegalArgumentException("Reversed dates");
        if(source==null||created<=0||Double.isNaN(threshold)||threshold<1||threshold>100||rows==null||rows.size()>2000)
            throw new IllegalArgumentException("Invalid report");
        this.source=source;this.created=created;this.threshold=threshold;
        if(policy==null)throw new IllegalArgumentException("Missing advisory policy");this.gradePolicy=policy;
        List<Row> copy=new ArrayList<>(rows);Set<String> ids=new HashSet<>();
        for(Row row:copy)if(row==null||!ids.add(row.id))throw new IllegalArgumentException("Duplicate report student");
        Collections.sort(copy,(a,b)->a.id.compareTo(b.id));this.rows=Collections.unmodifiableList(copy);
    }
    boolean warning(Row row){return source==Source.SERVER_SESSIONS
            ?AttendanceWarning.flagged(row.absent,row.eligible,threshold)
            :AttendanceWarning.flagged(row.unrecorded,row.eligible,threshold);}
    long[] totals(){long[] values=new long[4];for(Row row:rows){values[0]+=row.present;values[1]+=row.absent;values[2]+=row.excused;values[3]+=row.unrecorded;}return values;}
    String dataDigest(){
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
            for(String value:new String[]{"IRIAEGIS-REPORT-DATA-2",id,subject,subjectName,school,period,from,to,actor,source.name()})field(out,value);
            out.writeLong(created);out.writeDouble(threshold);out.writeInt(rows.size());
            for(double weight:new double[]{gradePolicy.onTime,gradePolicy.late,gradePolicy.excused,gradePolicy.absent})out.writeDouble(weight);
            for(Row r:rows){field(out,r.id);field(out,r.name);out.writeInt(r.eligible);out.writeInt(r.present);out.writeInt(r.absent);out.writeInt(r.excused);out.writeInt(r.unrecorded);out.writeInt(r.onTime);out.writeInt(r.late);}
            out.flush();return sha256(bytes.toByteArray());
        }catch(IOException error){throw new IllegalStateException(error);}
    }
    String qrPayload(){return "IRIAEGIS-REPORT:1:"+id+":"+dataDigest();}
    static String sha256(byte[] bytes){try{return hex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    static String hex(byte[] bytes){StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
    private static void field(DataOutputStream out,String value)throws IOException{
        if(value==null){out.writeInt(-1);return;}byte[] bytes=value.getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);
    }
    static String text(String value,int max,boolean blank){
        if(value==null)value="";
        if(value.length()>max||(!blank&&value.trim().isEmpty())||value.matches("(?s).*[\\p{Cntrl}].*"))throw new IllegalArgumentException("Invalid report text");
        return value;
    }
    static String date(String value){
        if(value==null||value.trim().isEmpty())return null;
        if(!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new IllegalArgumentException("Invalid date");
        SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);format.setLenient(false);format.setTimeZone(TimeZone.getTimeZone("UTC"));
        ParsePosition position=new ParsePosition(0);if(format.parse(value,position)==null||position.getIndex()!=10)throw new IllegalArgumentException("Invalid date");
        return value;
    }
}
