package com.iritech.irissample.auth;

import com.google.gson.annotations.SerializedName;

/** Account identity only; never a staff cache row or an attendance credential. */
public final class StudentIdentity {
    @SerializedName("account_id") public String accountId;
    @SerializedName("student_id") public String studentId;
    public String email;
    @SerializedName("full_name") public String fullName;
    public String role;

    public boolean isValid() {
        return present(accountId) && present(studentId) && present(email)
                && present(fullName) && "STUDENT".equals(role);
    }

    public boolean matches(StudentIdentity other) {
        return isValid() && other != null && other.isValid()
                && accountId.equals(other.accountId) && studentId.equals(other.studentId)
                && email.equals(other.email);
    }

    private static boolean present(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
