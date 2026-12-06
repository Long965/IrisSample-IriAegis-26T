package com.iritech.irissample;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import static org.junit.Assert.*;

public class StudentListOrderTest {
    @Test public void vietnameseNamesAndEqualNamesHaveStableCodeOrder() {
        assertEquals(Arrays.asList(2, 3, 1, 0), StudentListOrder.indices(
                Arrays.asList("Trần", "Đạt", "An", "An"),
                Arrays.asList("S00", "S01", "S03", "S04"), 0));
        assertEquals(Arrays.asList(0, 1, 2, 3), StudentListOrder.indices(
                Arrays.asList("Trần", "Đạt", "An", "An"),
                Arrays.asList("S00", "S01", "S03", "S04"), 1));
    }

    @Test public void emptySingletonAndTenThousandRowsRetainEveryIdentity() {
        assertTrue(StudentListOrder.indices(Collections.emptyList(), Collections.emptyList(), 0).isEmpty());
        assertEquals(Collections.singletonList(0), StudentListOrder.indices(
                Collections.singletonList(null), Collections.singletonList("S"), 3));
        ArrayList<String> names = new ArrayList<>(), ids = new ArrayList<>();
        for (int i = 0; i < 10000; i++) {
            names.add("Cùng tên");
            ids.add(String.format(java.util.Locale.ROOT, "S%05d", i));
        }
        ArrayList<Integer> ordered = StudentListOrder.indices(names, ids, 3);
        assertEquals(10000, new HashSet<>(ordered).size());
        assertEquals(Integer.valueOf(9999), ordered.get(0));
        assertEquals(Integer.valueOf(0), ordered.get(9999));
        assertEquals("S00000", ids.get(0)); // Caller data must remain unchanged.
    }
}
