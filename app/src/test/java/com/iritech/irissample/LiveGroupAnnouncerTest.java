package com.iritech.irissample;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiveGroupAnnouncerTest {
    private static Map<String, String> faces(String... pairs) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put(pairs[i], pairs[i + 1]);
        return result;
    }
    private static Set<String> ids(String... values) { return new HashSet<>(Arrays.asList(values)); }

    @Test public void everyonePassingIsThankedOnceWithoutNames() {
        LiveGroupAnnouncer a = new LiveGroupAnnouncer();
        Map<String, String> group = faces("A", "Nguyen Van An", "B", "Le Thi Binh");
        assertNull(a.frame(group, 0, ids("A"), 1000));
        LiveGroupAnnouncer.Speech done = a.frame(group, 0, ids("A", "B"), 2000);
        assertTrue(done.thanks); assertTrue(done.failed.isEmpty());
        assertNull(a.frame(group, 0, ids("A", "B"), 3000));
    }
    @Test public void onlyStudentsWhoDidNotPassAreCalledByGivenName() {
        LiveGroupAnnouncer a = new LiveGroupAnnouncer();
        Map<String, String> group = faces("A", "Nguyen Van An", "B", "Le Thi Binh", "C", "Tran Chi");
        assertNull(a.frame(group, 0, ids("C"), 1000));
        LiveGroupAnnouncer.Speech late = a.frame(group, 0, ids("C"), 1000 + LiveGroupAnnouncer.FAIL_MS);
        assertFalse(late.thanks); assertEquals(Arrays.asList("An", "Binh"), late.failed);
    }
    @Test public void leavingWithoutPassingIsCalledInFullWhenAlone() {
        LiveGroupAnnouncer a = new LiveGroupAnnouncer();
        a.frame(faces("A", "Nguyen Van An"), 0, ids(), 1000);
        a.frame(faces("A", "Nguyen Van An"), 0, ids(), 3000);
        LiveGroupAnnouncer.Speech gone = a.frame(faces(), 0, ids(), 3000 + LiveGroupAnnouncer.GONE_MS);
        assertEquals(Collections.singletonList("Nguyen Van An"), gone.failed);
    }
    @Test public void cancelledNamesAreSkippedAndStrangersAreNeverNamed() {
        LiveGroupAnnouncer a = new LiveGroupAnnouncer();
        a.ignore("A");
        assertNull(a.frame(faces("A", "An"), 1, ids(), 1000));
        LiveGroupAnnouncer.Speech late = a.frame(faces("A", "An"), 1, ids(), 1000 + LiveGroupAnnouncer.FAIL_MS);
        assertTrue(late.unknown); assertTrue(late.failed.isEmpty());
    }
    @Test public void sharedGivenNamesKeepTheMiddleName() {
        assertEquals(Arrays.asList("Van An", "Thi An"),
                LiveGroupAnnouncer.shortNames(Arrays.asList("Nguyen Van An", "Le Thi An")));
    }
}
