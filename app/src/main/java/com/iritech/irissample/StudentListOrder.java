package com.iritech.irissample;

import java.text.CollationKey;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Orders row indices so each student's name, code, courses and photo stay together. */
final class StudentListOrder {
    private StudentListOrder() {}

    // Resource options: name ascending/descending, code ascending/descending.
    static ArrayList<Integer> indices(List<String> names, List<String> ids, int order) {
        if (names.size() != ids.size()) throw new IllegalArgumentException("Mismatched student rows");
        Collator collator = Collator.getInstance(new Locale("vi", "VN"));
        collator.setStrength(Collator.PRIMARY);
        ArrayList<Integer> result = new ArrayList<>(ids.size());
        CollationKey[] keys = new CollationKey[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            result.add(i);
            keys[i] = collator.getCollationKey(names.get(i) == null ? "" : names.get(i));
        }
        Collections.sort(result, (a, b) -> {
            int compared = order >= 2
                    ? ids.get(a).compareToIgnoreCase(ids.get(b)) : keys[a].compareTo(keys[b]);
            if (order == 1 || order == 3) compared = Integer.compare(0, compared);
            // Same names always have a stable code tie-breaker across pages and refreshes.
            return compared != 0 ? compared : ids.get(a).compareTo(ids.get(b));
        });
        return result;
    }
}
