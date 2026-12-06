package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.Objects;

/** Recovery may be unauthenticated; pin its dataset without requiring a staff session. */
final class PasswordRecoveryContext {
    private PasswordRecoveryContext() { }

    static Bundle capture(Context context) {
        Bundle result = ExistingStudentEnrollmentRepository.identity(context);
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        result.putLong("generation", prefs.getSessionGeneration());
        result.putBoolean("transition", prefs.isAccountTransitionPending());
        result.putBoolean("invalid", prefs.isScopeInvalid());
        StudentSession student = StudentSession.current(context);
        result.putString("student", student == null ? null : student.studentId);
        return result;
    }

    static boolean matches(Context context, Bundle original) {
        if (original == null) return false;
        Bundle current = capture(context);
        for (String key : current.keySet()) {
            if (!Objects.equals(original.get(key), current.get(key))) return false;
        }
        return true;
    }
}
