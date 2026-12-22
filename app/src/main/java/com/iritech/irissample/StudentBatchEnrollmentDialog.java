package com.iritech.irissample;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;
import java.util.ArrayList;

/** Assigns the global list's captured stable IDs to one authorized course. */
public final class StudentBatchEnrollmentDialog extends DialogFragment {
    static final String TAG = "student-batch-enrollment", RESULT = "student-batch-enrollment-saved";
    private StudentBatchEnrollmentViewModel model;
    private StudentBatchEnrollmentViewModel.State state;
    private ListView courses;
    private TextView status;
    private String selectedCourse;
    private boolean observing;

    static void show(FragmentActivity activity, java.util.Collection<String> ids, Bundle identity) {
        if (ids.isEmpty() || activity.getSupportFragmentManager().isStateSaved()
                || activity.getSupportFragmentManager().findFragmentByTag(TAG) != null) return;
        Bundle args = new Bundle();
        args.putStringArrayList("students", new ArrayList<>(ids)); args.putBundle("identity", identity);
        StudentBatchEnrollmentDialog dialog = new StudentBatchEnrollmentDialog();
        dialog.setArguments(args); dialog.showNow(activity.getSupportFragmentManager(), TAG);
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) selectedCourse = saved.getString("course");
        model = new ViewModelProvider(this).get(StudentBatchEnrollmentViewModel.class);
        model.initialize(requireContext(), requireArguments().getBundle("identity"),
                requireArguments().getStringArrayList("students"));
    }

    @NonNull @Override public Dialog onCreateDialog(Bundle saved) {
        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding, padding, padding);
        status = new TextView(requireContext()); status.setId(android.R.id.message); FeatureUi.status(status); content.addView(status);
        courses = new ListView(requireContext()); courses.setId(android.R.id.list);
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        courses.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        content.addView(courses, new LinearLayout.LayoutParams(-1,
                FeatureUi.dp(requireContext(), Math.min(240, Math.max(96, getResources().getConfiguration().screenHeightDp / 3)))));
        courses.setOnItemClickListener((parent, view, position, id) -> {
            if (state != null && !state.loading && !state.saving && position < state.courses.size()) {
                selectedCourse = state.courses.get(position).id; render();
            }
        });
        return new AlertDialog.Builder(requireContext()).setTitle(R.string.student_batch_assign)
                .setView(content).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.student_batch_assign, null).create();
    }

    @Override public void onStart() {
        super.onStart();
        ((AlertDialog) requireDialog()).getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> model.save(selectedCourse));
        if (!observing) {
            observing = true;
            model.state.observe(this, next -> {
            state = next;
            if (next.saved) {
                getParentFragmentManager().setFragmentResult(RESULT, new Bundle());
                dismissAllowingStateLoss();
            } else {
                if (model.businessError != null) {
                    android.widget.Toast.makeText(requireContext(), model.businessError.message(requireContext()), android.widget.Toast.LENGTH_LONG).show();
                    model.businessError = null;
                }
                render();
            }
            });
        }
        render();
    }

    private void render() {
        if (state == null || getDialog() == null) return;
        boolean busy = state.loading || state.saving;
        setCancelable(!state.saving);
        ((AlertDialog) requireDialog()).getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!state.saving);
        ArrayList<String> labels = new ArrayList<>(); int selected = -1;
        for (int i = 0; i < state.courses.size(); i++) {
            StudentBatchEnrollmentViewModel.Course course = state.courses.get(i);
            labels.add(course.label); if (course.id.equals(selectedCourse)) selected = i;
        }
        courses.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_single_choice, labels));
        if (selected >= 0) courses.setItemChecked(selected, true);
        courses.setEnabled(!busy && !state.failed);
        status.setText(state.failed ? R.string.student_batch_failed : state.loading ? R.string.student_list_loading
                : state.saving ? R.string.student_batch_saving : state.courses.isEmpty()
                ? R.string.student_batch_no_courses : R.string.student_batch_choose_course);
        ((AlertDialog) requireDialog()).getButton(AlertDialog.BUTTON_POSITIVE)
                .setEnabled(!busy && !state.failed && selected >= 0);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out); out.putString("course", selectedCourse);
    }
}
