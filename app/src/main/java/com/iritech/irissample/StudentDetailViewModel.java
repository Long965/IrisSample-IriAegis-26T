package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Retains loading and membership work across rotation without retaining the Activity. */
public final class StudentDetailViewModel extends ViewModel {
    static final class State {
        final StudentDetailRepository.Profile profile;
        final Bitmap avatar;
        final String error;
        final boolean loading;
        final boolean accessEndedAfterWithdrawal;
        State(StudentDetailRepository.Profile profile, Bitmap avatar, String error, boolean loading) {
            this(profile, avatar, error, loading, false);
        }
        State(StudentDetailRepository.Profile profile, Bitmap avatar, String error, boolean loading,
              boolean accessEndedAfterWithdrawal) {
            this.profile = profile; this.avatar = avatar; this.error = error; this.loading = loading;
            this.accessEndedAfterWithdrawal = accessEndedAfterWithdrawal;
        }
    }
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private StudentDetailRepository repository;
    private String studentId;
    private volatile boolean closed;
    private boolean busy;

    LiveData<State> state() { return state; }
    void initialize(Context context, String email, String id) {
        if (repository != null) return;
        repository = new StudentDetailRepository(context, email);
        studentId = id;
    }
    boolean sameIdentity() { return repository != null && repository.sameIdentity(); }
    void refresh() { execute(null, false); }
    void changeMembership(String subjectId, boolean enroll) { execute(subjectId, enroll); }

    private void execute(String subjectId, boolean enroll) {
        if (busy || closed || repository == null) return;
        busy = true;
        // Clear any old projection while rechecking authorization.
        state.setValue(new State(null, null, null, true));
        worker.execute(() -> {
            State next;
            boolean withdrawn = false;
            try {
                if (subjectId != null) {
                    repository.changeMembership(studentId, subjectId, enroll);
                    withdrawn = !enroll;
                }
                StudentDetailRepository.Profile profile = repository.load(studentId);
                withdrawn = false;
                Bitmap avatar = ImageCache.loadThumbnail(profile.photo, 4);
                next = new State(profile, avatar, null, false);
            } catch (SubjectRemote.UnenrollException error) {
                next = new State(null, null, error.getMessage(), false);
            } catch (SecurityException denied) {
                next = withdrawn ? new State(null, null, null, false, true)
                        : new State(null, null, "Bạn không có quyền thực hiện thao tác này.", false);
            } catch (Exception error) {
                next = new State(null, null, UserErrorMessages.from(error, "Không thể tải hồ sơ. Vui lòng thử lại."), false);
            }
            if (!closed) {
                State result = next;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    busy = false;
                    if (!closed) state.setValue(sameIdentity() ? result
                            : new State(null, null, "Phiên làm việc đã thay đổi. Vui lòng đăng nhập lại.", false));
                });
            }
        });
    }
    @Override protected void onCleared() { closed = true; worker.shutdown(); }
}
