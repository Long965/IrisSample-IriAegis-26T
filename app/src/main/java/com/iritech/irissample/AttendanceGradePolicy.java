package com.iritech.irissample;

import java.util.Locale;

/** User-configurable advisory policy, never an authoritative academic result. */
final class AttendanceGradePolicy {
    final double onTime, late, excused, absent;
    AttendanceGradePolicy(double onTime,double late,double excused,double absent) {
        for(double weight:new double[]{onTime,late,excused,absent})
            if(Double.isNaN(weight)||Double.isInfinite(weight)||weight<0||weight>1)throw new IllegalArgumentException("Weights must be between zero and one");
        this.onTime=onTime;this.late=late;this.excused=excused;this.absent=absent;
    }
    static AttendanceGradePolicy defaults(){return new AttendanceGradePolicy(1,.75,.5,0);}
    Double score(int onTime,int late,int excused,int absent) {
        if(onTime<0||late<0||excused<0||absent<0)throw new IllegalArgumentException("Negative counts");
        long count=(long)onTime+late+excused+absent;
        return count==0?null:10d*(onTime*this.onTime+late*this.late+excused*this.excused+absent*this.absent)/count;
    }
    String description(){return String.format(Locale.ROOT,"Đúng giờ %.2f · Muộn %.2f · Có phép %.2f · Vắng %.2f",onTime,late,excused,absent);}
}
