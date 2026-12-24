package com.iritech.irissample;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;
import java.util.ArrayList;
import java.util.HashSet;

/** Adds memberships only; restored by FragmentManager through Activity recreation. */
public final class ExistingStudentEnrollmentDialog extends DialogFragment {
    static final String TAG = "existing-student-enrollment";
    static final String RESULT = "existing-student-enrollment-saved";
    private static final int PAGE_SIZE = 20;
    private final HashSet<String> selected = new HashSet<>();
    private final ArrayList<String> visibleIds = new ArrayList<>();
    private final ArrayList<Integer> matches = new ArrayList<>();
    private ExistingStudentEnrollmentViewModel model;
    private ExistingStudentEnrollmentViewModel.State state;
    private ArrayAdapter<String> adapter;
    private ListView list;
    private EditText search;
    private TextView empty, pageSummary;
    private Button previous, next;
    private int page;
    private String query = "";

    public ExistingStudentEnrollmentDialog() { }

    static void show(FragmentActivity activity, String subjectId) {
        if (!AccessPolicy.can(DatabaseHelper.getInstance(activity), AccessPolicy.Action.STUDENT_EDIT, subjectId)
                || activity.getSupportFragmentManager().isStateSaved()
                || activity.getSupportFragmentManager().findFragmentByTag(TAG) != null) return;
        Bundle arguments = new Bundle();
        arguments.putString("subject", subjectId);
        arguments.putBundle("identity", ExistingStudentEnrollmentRepository.identity(activity));
        ExistingStudentEnrollmentDialog fragment = new ExistingStudentEnrollmentDialog();
        fragment.setArguments(arguments);
        fragment.showNow(activity.getSupportFragmentManager(), TAG);
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            query = savedInstanceState.getString("query", "");
            page = savedInstanceState.getInt("page", 0);
            ArrayList<String> ids = savedInstanceState.getStringArrayList("selected");
            if (ids != null) selected.addAll(ids);
        }
        model = new ViewModelProvider(this).get(ExistingStudentEnrollmentViewModel.class);
        model.initialize(requireContext(), requireArguments().getString("subject"),
                requireArguments().getBundle("identity"));
    }

    @NonNull @Override public Dialog onCreateDialog(Bundle savedInstanceState) {
        android.content.Context context = requireContext();
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, 0, padding, 0);
        search = new EditText(context);
        search.setId(android.R.id.input);
        search.setSaveEnabled(false);
        search.setSingleLine(true);
        search.setHint(R.string.student_existing_search);
        search.setText(query);
        FeatureUi.input(search);
        content.addView(search);
        empty = new TextView(context);
        FeatureUi.body(empty);
        empty.setPadding(0, padding, 0, padding);
        list = new ListView(context);
        list.setId(android.R.id.list);
        list.setSaveEnabled(false);
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        content.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        content.addView(list, new LinearLayout.LayoutParams(-1,
                FeatureUi.dp(context, Math.min(300, Math.max(96, getResources().getConfiguration().screenHeightDp / 3))), 1f));
        list.setEmptyView(empty);
        pageSummary = new TextView(context);
        FeatureUi.body(pageSummary);
        pageSummary.setId(R.id.enrollmentPageSummary);
        pageSummary.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(pageSummary, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout pager = new LinearLayout(context);
        previous = new Button(context);
        previous.setId(R.id.enrollmentPrevious);
        previous.setText(R.string.student_page_previous);
        next = new Button(context);
        next.setId(R.id.enrollmentNext);
        next.setText(R.string.student_page_next);
        FeatureUi.styleButton(previous, false); FeatureUi.styleButton(next, false);
        LinearLayout.LayoutParams previousParams = new LinearLayout.LayoutParams(0, -2, 1f);
        previousParams.setMarginEnd(getResources().getDimensionPixelSize(R.dimen.ui_spacing_sm));
        pager.addView(previous, previousParams);
        pager.addView(next, new LinearLayout.LayoutParams(0, -2, 1f));
        content.addView(pager, new LinearLayout.LayoutParams(-1, -2));
        adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_multiple_choice,
                new ArrayList<>());
        list.setAdapter(adapter);
        previous.setOnClickListener(view -> { page--; render(); });
        next.setOnClickListener(view -> { page++; render(); });
        list.setOnItemClickListener((parent, view, position, rowId) -> {
            if (state == null || state.loading || state.saving || position >= visibleIds.size()) return;
            String id = visibleIds.get(position);
            if (!selected.add(id)) selected.remove(id);
            render();
        });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString(); page = 0; render();
            }
            public void afterTextChanged(Editable s) { }
        });
        return new AlertDialog.Builder(context).setTitle(R.string.student_choose_existing)
                .setView(content).setPositiveButton(R.string.subject_add_students, null)
                .setNegativeButton(android.R.string.cancel, null).create();
    }

    @Override public void onStart() {
        super.onStart();
        AlertDialog dialog = (AlertDialog) requireDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                view -> model.save(new ArrayList<>(selected)));
        // Observe this Fragment's lifecycle; observers are removed before old dialog views die.
        model.state().removeObservers(this);
        model.state().observe(this, value -> {
            state = value;
            if (state.failed || !model.authorized()) {
                AppNotice.makeText(requireContext(), R.string.student_existing_failed, Toast.LENGTH_LONG).show();
                dismissAllowingStateLoss();
            } else if (state.saved) {
                Bundle result = new Bundle();
                result.putString("subject", requireArguments().getString("subject"));
                getParentFragmentManager().setFragmentResult(RESULT, result);
                AppNotice.makeText(requireContext(), getString(R.string.student_existing_added, state.added),
                        Toast.LENGTH_SHORT).show();
                dismissAllowingStateLoss();
            } else {
                if (model.businessError != null) {
                    AppNotice.makeText(requireContext(), model.businessError.message(requireContext()), Toast.LENGTH_LONG).show();
                    model.businessError = null;
                }
                render();
            }
        });
    }

    private void render() {
        if (state == null || getDialog() == null || adapter == null) return;
        matches.clear();
        for (int i = 0; i < state.rows.size(); i++) {
            if (VietnameseStringUtils.containsIgnoreCaseAndAccents(state.rows.get(i).label, query.trim()))
                matches.add(i);
        }
        if (!state.loading) {
            HashSet<String> available = new HashSet<>();
            for (ExistingStudentEnrollmentRepository.Row row : state.rows) available.add(row.id);
            selected.retainAll(available);
        }
        int pages = Math.max(1, (matches.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        // Preserve the saved page while the initial query is in flight.
        if (!state.loading) page = Math.max(0, Math.min(page, pages - 1));
        int start = state.loading ? 0 : page * PAGE_SIZE;
        int end = Math.min(start + PAGE_SIZE, matches.size());
        adapter.clear();
        visibleIds.clear();
        list.clearChoices();
        for (int position = start; position < end; position++) {
            ExistingStudentEnrollmentRepository.Row row = state.rows.get(matches.get(position));
            visibleIds.add(row.id);
            adapter.add(row.label);
        }
        adapter.notifyDataSetChanged();
        for (int i = 0; i < visibleIds.size(); i++) list.setItemChecked(i, selected.contains(visibleIds.get(i)));
        boolean enabled = !state.loading && !state.saving;
        search.setEnabled(enabled);
        list.setEnabled(enabled);
        previous.setEnabled(enabled && page > 0);
        next.setEnabled(enabled && page + 1 < pages);
        empty.setText(state.loading ? R.string.student_existing_loading
                : state.rows.isEmpty() ? R.string.student_existing_none : R.string.student_existing_no_match);
        pageSummary.setText(state.loading ? "" : getString(R.string.student_page_summary, page + 1, pages)
                + " · " + getString(R.string.student_page_range,
                matches.isEmpty() ? 0 : start + 1, end, matches.size()));
        AlertDialog dialog = (AlertDialog) getDialog();
        Button add = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (add != null) {
            add.setEnabled(enabled && !selected.isEmpty());
            add.setText(state.saving ? getString(R.string.student_existing_saving)
                    : getString(R.string.student_existing_add_count, selected.size()));
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!state.saving);
        }
        setCancelable(!state.saving);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("query", query);
        outState.putInt("page", page);
        outState.putStringArrayList("selected", new ArrayList<>(selected));
    }

    @Override public void onStop() {
        model.state().removeObservers(this);
        super.onStop();
    }

    @Override public void onDestroyView() {
        adapter = null; list = null; search = null; empty = null;
        pageSummary = null; previous = null; next = null;
        super.onDestroyView();
    }
}
