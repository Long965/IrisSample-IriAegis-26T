package com.iritech.irissample;

import android.os.Bundle;
import android.widget.*;

/** Shared editor keeps analytics and exports on the same explicit formula. */
final class AttendanceGradeFields {
    final EditText[] fields=new EditText[4];
    AttendanceGradeFields(LinearLayout parent,AttendanceGradePolicy policy,Bundle saved){
        FeatureUi.heading(FeatureUi.text(parent,parent.getContext().getString(R.string.grade_title)));
        FeatureUi.text(parent,parent.getContext().getString(R.string.grade_notice));
        int[] labels={R.string.grade_on_time,R.string.grade_late,R.string.grade_excused,R.string.grade_absent};
        double[] values={policy.onTime,policy.late,policy.excused,policy.absent};
        for(int i=0;i<4;i++){
            TextView label=FeatureUi.text(parent,parent.getContext().getString(labels[i]));FeatureUi.label(label);
            EditText field=new EditText(parent.getContext());field.setId(android.view.View.generateViewId());label.setLabelFor(field.getId());
            field.setSaveEnabled(false);field.setSingleLine(true);field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
            field.setText(saved==null?Double.toString(values[i]):saved.getString("grade_weight_"+i,Double.toString(values[i])));
            FeatureUi.input(field);parent.addView(field);fields[i]=field;
        }
    }
    AttendanceGradePolicy read(){
        double[] weights=new double[4];
        for(int i=0;i<4;i++)try{
            weights[i]=Double.parseDouble(fields[i].getText().toString().trim().replace(',','.'));
            if(Double.isNaN(weights[i])||Double.isInfinite(weights[i])||weights[i]<0||weights[i]>1)throw new IllegalArgumentException();
        }catch(IllegalArgumentException e){fields[i].setError(fields[i].getContext().getString(R.string.grade_invalid));throw e;}
        return new AttendanceGradePolicy(weights[0],weights[1],weights[2],weights[3]);
    }
    void save(Bundle out){for(int i=0;i<4;i++)out.putString("grade_weight_"+i,fields[i].getText().toString());}
    void enabled(boolean value){for(EditText field:fields)field.setEnabled(value);}
}
