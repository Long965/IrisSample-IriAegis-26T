package com.iritech.irissample;

import android.content.Context;

/** Explicit trusted principal for persistence tests; fixture creation does not enqueue server writes. */
public final class AuthorizedTestSession {
    private AuthorizedTestSession() { }
    public static void start(Context context) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        helper.applyRemote(() -> helper.getWritableDatabase().execSQL(
                "INSERT OR IGNORE INTO admin(admin_id,email,password,full_name,role) "
                        + "VALUES('policy-fixture','policy-fixture@example.invalid','fixture-only','QA','SUPER_ADMIN')"));
        AccessPolicy.signIn("policy-fixture@example.invalid");
    }
}
