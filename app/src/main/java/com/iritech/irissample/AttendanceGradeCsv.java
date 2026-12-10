package com.iritech.irissample;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Same immutable report input/policy as PDF. Text cells are protected against spreadsheet formulas. */
final class AttendanceGradeCsv {
    static byte[] render(AttendancePdfSnapshot data){
        StringBuilder csv=new StringBuilder("\uFEFF");
        row(csv,"report_id","subject_id","date_from","date_to","student_id","name","eligible","on_time","late","absent","excused","unrecorded","recorded","advisory_score_10","weight_on_time","weight_late","weight_excused","weight_absent","formula","source");
        for(var r:data.rows){
            Double score=r.grade(data.gradePolicy);
            row(csv,data.id,data.subject,data.from,data.to,r.id,r.name,""+r.eligible,r.onTime<0?"":""+r.onTime,r.late<0?"":""+r.late,
                    ""+r.absent,""+r.excused,""+r.unrecorded,""+(r.eligible-r.unrecorded),score==null?"":String.format(Locale.ROOT,"%.2f",score),
                    ""+data.gradePolicy.onTime,""+data.gradePolicy.late,""+data.gradePolicy.excused,""+data.gradePolicy.absent,
                    "ADVISORY: 10 * weighted recorded outcomes / recorded outcomes; UNRECORDED excluded; blank score means insufficient status data",data.source.name());
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }
    private static void row(StringBuilder out,String... values){
        for(int i=0;i<values.length;i++){
            if(i>0)out.append(',');String value=values[i]==null?"":values[i];
            String trimmed=value.trim();
            if(!trimmed.isEmpty()&&"=+-@".indexOf(trimmed.charAt(0))>=0)value="'"+value;
            out.append('"').append(value.replace("\"","\"\"")).append('"');
        }out.append("\r\n");
    }
}
