package com.iritech.irissample;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.*;

/** Pure recurring timetable calculation. Occurrences are half-open [start,end). */
final class SmartSchedulePlanner {
    static final TimeZone ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
    static final long MINUTE = 60_000L;
    static final class Course {
        final String id, name, slot, from, to;
        Course(String id,String name,String slot,String from,String to) {
            this.id=id; this.name=name; this.slot=slot; this.from=from; this.to=to;
        }
    }
    static final class Occurrence {
        final Course course;
        final long start,end;
        Occurrence(Course course,long start,long end) { this.course=course; this.start=start; this.end=end; }
        boolean ongoing(long now) { return start<=now && now<end; }
        String key() { return course.id+":"+start+":"+end; }
    }
    private static Long date(String text) {
        if(text==null || text.trim().isEmpty()) return null;
        for(String pattern:new String[]{"dd/MM/yyyy","yyyy-MM-dd"}) {
            SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.ROOT); f.setTimeZone(ZONE); f.setLenient(false);
            ParsePosition p=new ParsePosition(0); Date parsed=f.parse(text,p);
            if(parsed!=null && p.getIndex()==text.length()) return parsed.getTime();
        }
        throw new IllegalArgumentException("Invalid semester date");
    }
    /** True when today (Vietnam time) falls inside the semester; a blank bound is open, a malformed one is never inferred. */
    static boolean inSemester(String fromText,String toText,long now) {
        try {
            Long from=date(fromText),to=date(toText);
            if(from!=null && to!=null && from>to) return false;
            Calendar day=Calendar.getInstance(ZONE,Locale.ROOT); day.setTimeInMillis(now);
            day.set(Calendar.HOUR_OF_DAY,0); day.set(Calendar.MINUTE,0); day.set(Calendar.SECOND,0); day.set(Calendar.MILLISECOND,0);
            long midnight=day.getTimeInMillis();
            return (from==null || midnight>=from) && (to==null || midnight<=to);
        } catch(IllegalArgumentException invalid) { return false; }
    }
    static List<Occurrence> upcoming(List<Course> courses,long now,int days) {
        if(days<1 || days>8) throw new IllegalArgumentException();
        List<Occurrence> result=new ArrayList<>();
        for(Course course:courses) {
            if(course.slot==null || !AttendanceTimeUtils.isValidTimeSlot(course.slot)) continue;
            try {
                Long from=date(course.from),to=date(course.to);
                if(from!=null && to!=null && from>to) continue;
                Matcher times=Pattern.compile("(\\d{1,2}):(\\d{2})").matcher(course.slot);
                times.find(); int start=Integer.parseInt(times.group(1))*60+Integer.parseInt(times.group(2));
                times.find(); int end=Integer.parseInt(times.group(1))*60+Integer.parseInt(times.group(2));
                Set<Integer> weekdays=new HashSet<>();
                Matcher day=Pattern.compile("thứ\\s*([2-7])|chủ nhật",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(course.slot);
                while(day.find()) weekdays.add(day.group(1)==null?Calendar.SUNDAY:Integer.parseInt(day.group(1)));
                Calendar base=Calendar.getInstance(ZONE,Locale.ROOT); base.setTimeInMillis(now);
                base.set(Calendar.HOUR_OF_DAY,0); base.set(Calendar.MINUTE,0); base.set(Calendar.SECOND,0); base.set(Calendar.MILLISECOND,0);
                base.add(Calendar.DATE,-1);
                for(int i=0;i<=days;i++,base.add(Calendar.DATE,1)) {
                    long midnight=base.getTimeInMillis();
                    if(!weekdays.contains(base.get(Calendar.DAY_OF_WEEK)) || from!=null&&midnight<from || to!=null&&midnight>to) continue;
                    long s=midnight+start*MINUTE, e=midnight+(end+(end<start?1440:0))*MINUTE;
                    if(e>now) result.add(new Occurrence(course,s,e));
                }
            } catch(IllegalArgumentException ignored) { /* Invalid schedules are never inferred as daily. */ }
        }
        Collections.sort(result,(a,b)->{int order=Long.compare(a.start,b.start);return order==0?a.course.id.compareTo(b.course.id):order;});
        return result;
    }
}
