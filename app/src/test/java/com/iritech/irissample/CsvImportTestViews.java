package com.iritech.irissample;

import android.app.Activity;
import android.view.View;
import android.widget.Button;
import static org.junit.Assert.*;

/** Resolves the real layout resource without relying on the unit-test compile-time R stub. */
final class CsvImportTestViews {
    private CsvImportTestViews() { }

    static Button chooseCsvButton(Activity activity) {
        // Resource lookup uses the runtime application ID, which differs from the Java namespace.
        int id = activity.getResources().getIdentifier("btnChooseCsv", "id", activity.getPackageName());
        assertNotEquals("activity_import_csv must declare btnChooseCsv", 0, id);
        View view = activity.findViewById(id);
        assertNotNull("btnChooseCsv must be present in the activity layout", view);
        assertTrue("btnChooseCsv must be a Button", view instanceof Button);
        return (Button) view;
    }
}
