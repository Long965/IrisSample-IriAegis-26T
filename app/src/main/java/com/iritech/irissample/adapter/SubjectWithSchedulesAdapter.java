package com.iritech.irissample.adapter;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.iritech.irissample.CourseTone;
import com.iritech.irissample.R;
import com.iritech.irissample.model.SubjectWithSchedules;

import java.util.List;

/**
 * Adapter đơn giản cho danh sách môn học
 * Không hiển thị schedule, chỉ thông tin cơ bản
 */
public class SubjectWithSchedulesAdapter extends RecyclerView.Adapter<SubjectWithSchedulesAdapter.ViewHolder> {

    private Context context;
    private List<SubjectWithSchedules> subjectList;
    private OnSubjectActionListener listener;
    /** Chỉ bật ở màn có xử lý onCheckinClick. */
    public boolean checkinShortcut;

    public interface OnSubjectActionListener {
        void onSubjectClick(SubjectWithSchedules subject);
        void onViewStudentsClick(SubjectWithSchedules subject);
        void onHistoryClick(SubjectWithSchedules subject);
        /** Mở nhanh danh sách chưa điểm danh; màn nào không hỗ trợ thì bỏ qua. */
        default void onCheckinClick(SubjectWithSchedules subject) { }
        void onImportStudentsClick(SubjectWithSchedules subject);
        void onMoreOptionsClick(SubjectWithSchedules subject, View anchor);
    }

    public SubjectWithSchedulesAdapter(Context context, List<SubjectWithSchedules> subjectList) {
        this.context = context;
        this.subjectList = subjectList;
    }

    public void setOnSubjectActionListener(OnSubjectActionListener listener) {
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_subject, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SubjectWithSchedules subject = subjectList.get(position);
        
        holder.txtSubjectId.setText(subject.getSubjectId());
        holder.txtSubjectName.setText(subject.getSubjectName());
        if (subject.getStudentCount() >= 0) {
            holder.txtStudentCount.setText(subject.getStudentCount() == 0 ? "Chưa có sinh viên · Thêm SV để điểm danh"
                    : context.getString(R.string.subject_student_count, subject.getStudentCount()));
            holder.txtStudentCount.setVisibility(View.VISIBLE);
        } else {
            holder.txtStudentCount.setVisibility(View.GONE);
        }

        // Hiển thị khung giờ học
        String timeSlot = subject.getTimeSlot();
        if (!TextUtils.isEmpty(timeSlot)) {
            holder.txtTimeSlot.setText(subject.isInTerm() && com.iritech.irissample.ClassTime.isNow(timeSlot)
                    ? timeSlot + " • Đang đến giờ học" : timeSlot);
            holder.layoutTimeSlot.setVisibility(View.VISIBLE);
        } else {
            holder.layoutTimeSlot.setVisibility(View.GONE);
        }

        // Hiển thị giảng viên hoặc trạng thái chưa phân công
        if (subject.isAssigned() && subject.getInstructorName() != null) {
            holder.txtCreatedBy.setText(subject.getInstructorName());
            holder.imgInstructorIcon.setImageResource(R.drawable.ic_person);
        } else {
            holder.txtCreatedBy.setText("Chưa phân công giảng viên");
            holder.imgInstructorIcon.setImageResource(R.drawable.ic_warning);
        }

        com.iritech.irissample.AttendanceSummaryText.Info info =
                com.iritech.irissample.AttendanceSummaryText.info(context, subject.getSubjectId());
        String warning = info.warning;
        holder.txtAttendanceWarning.setText(warning);
        holder.txtAttendanceWarning.setVisibility(warning.isEmpty() ? View.GONE : View.VISIBLE);

        holder.ring.show(info.present < 0 ? 0 : 100, info.present, info.present < 0 ? "–" : info.present + "%", "");
        if (info.present >= 0) holder.ring.setContentDescription(info.present + "% " + context.getString(R.string.ring_present));
        holder.ringLabel.setVisibility(info.present < 0 ? View.INVISIBLE : View.VISIBLE);
        paintHead(holder, subject.getSubjectId(), subject.isInTerm() && com.iritech.irissample.ClassTime.isNow(timeSlot));

        // Click vào item
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onSubjectClick(subject);
            }
        });

        // Môn học hôm nay hoặc chưa đặt lịch thì có nút điểm danh ngay
        boolean today = !com.iritech.irissample.AttendanceTimeUtils.isValidTimeSlot(timeSlot)
                || com.iritech.irissample.AttendanceTimeUtils.isScheduledToday(timeSlot);
        holder.btnCheckinNow.setVisibility(checkinShortcut && today && subject.isInTerm()
                && com.iritech.irissample.AttendanceSummaryText.canCheckin(context, subject.getSubjectId())
                ? View.VISIBLE : View.GONE);
        holder.btnCheckinNow.setEnabled(holder.btnCheckinNow.getVisibility() == View.VISIBLE
                && com.iritech.irissample.AttendanceRoster.hasStudents(context, subject.getSubjectId()));
        holder.btnCheckinNow.setOnClickListener(v -> {
            if (listener != null) listener.onCheckinClick(subject);
        });

        // Nút xem sinh viên
        holder.btnViewStudents.setOnClickListener(v -> {
            if (listener != null) {
                listener.onViewStudentsClick(subject);
            }
        });

        // Nút import sinh viên
        holder.itemView.findViewById(R.id.subjectDetailLegacyReports).setOnClickListener(v -> {
            if (listener != null) listener.onHistoryClick(subject);
        });
        holder.btnImportStudents.setOnClickListener(v -> {
            if (listener != null) {
                listener.onImportStudentsClick(subject);
            }
        });

        // Nút menu options (Xóa môn học)
        holder.btnMoreOptions.setOnClickListener(v -> {
            if (listener != null) {
                listener.onMoreOptionsClick(subject, v);
            }
        });
    }

    private void paintHead(ViewHolder holder, String subjectId, boolean now) {
        int ink = CourseTone.forSubject(subjectId).paint(holder.head, holder.ring);
        holder.divider.setVisibility(View.GONE);
        holder.txtSubjectId.setTextColor(ink);
        holder.txtSubjectName.setTextColor(ink);
        holder.txtTimeSlot.setTextColor(ink);
        holder.txtTimeSlot.setTypeface(null, now ? Typeface.BOLD : Typeface.NORMAL);
        holder.txtStudentCount.setTextColor(ink);
        holder.ringLabel.setTextColor(ink);
        holder.btnMoreOptions.setTextColor(ink);
        holder.imgTimeIcon.setColorFilter(ink);
        holder.txtCreatedBy.setTextColor(ink);
        holder.imgInstructorIcon.setColorFilter(ink);
        holder.txtAttendanceWarning.setTextColor(color(R.color.colorDangerText));
    }

    private int color(int id) { return ContextCompat.getColor(context, id); }

    @Override
    public int getItemCount() {
        return subjectList.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        TextView txtSubjectId, txtSubjectName, txtCreatedBy, txtTimeSlot, txtStudentCount, txtAttendanceWarning, ringLabel;
        ImageView imgInstructorIcon, imgTimeIcon;
        com.iritech.irissample.IrisRing ring;
        View head, divider;
        LinearLayout layoutTimeSlot;
        Button btnViewStudents, btnImportStudents, btnMoreOptions, btnCheckinNow;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            ring = itemView.findViewById(R.id.subjectRing);
            ringLabel = itemView.findViewById(R.id.subjectRingLabel);
            head = itemView.findViewById(R.id.subjectHead);
            divider = itemView.findViewById(R.id.subjectDivider);
            imgTimeIcon = itemView.findViewById(R.id.imgTimeIcon);
            txtSubjectId = itemView.findViewById(R.id.txtSubjectId);
            txtSubjectName = itemView.findViewById(R.id.txtSubjectName);
            txtStudentCount = itemView.findViewById(R.id.txtStudentCount);
            txtCreatedBy = itemView.findViewById(R.id.txtCreatedBy);
            txtTimeSlot = itemView.findViewById(R.id.txtTimeSlot);
            txtAttendanceWarning = itemView.findViewById(R.id.txtAttendanceWarning);
            imgInstructorIcon = itemView.findViewById(R.id.imgInstructorIcon);
            layoutTimeSlot = itemView.findViewById(R.id.layoutTimeSlot);
            btnViewStudents = itemView.findViewById(R.id.btnViewStudents);
            btnImportStudents = itemView.findViewById(R.id.btnImportStudents);
            btnMoreOptions = itemView.findViewById(R.id.btnMoreOptions);
            btnCheckinNow = itemView.findViewById(R.id.btnCheckinNow);
        }
    }
}
