package com.iritech.irissample;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class CalendarFactsTest {
    @Test public void concurrentEditsPreserveRemoteChangesAndExplicitRemovals() {
        CalendarFacts base = new CalendarFacts(), local = new CalendarFacts(), remote = new CalendarFacts();
        base.sessions.add("20240101");
        remote.sessions.addAll(Arrays.asList("20240101", "20240102"));
        local.sessions.add("20240103");
        local.excused.put("A", Collections.singleton("20240103"));
        remote.excused.put("A", Collections.singleton("20240102"));
        remote.joined.put("B", "20240102");
        CalendarFacts result = CalendarFacts.merge(base, local, remote, new ArrayList<>(), false);
        assertEquals(new TreeSet<>(Arrays.asList("20240102","20240103")), result.sessions);
        assertEquals(result.sessions, result.exemptions("A"));
        assertEquals(remote.joined, result.joined);
    }

    @Test public void sameStudentDateConflictRequiresAnExplicitChoice() {
        CalendarFacts base = new CalendarFacts(), local = new CalendarFacts(), remote = new CalendarFacts();
        base.joined.put("A", "20240101");
        remote.joined.put("A", "20240102");
        List<String> conflicts = new ArrayList<>();
        CalendarFacts result = CalendarFacts.merge(base, local, remote, conflicts, false);
        assertEquals(1, conflicts.size());
        assertEquals(remote.joined, result.joined);
        assertTrue(CalendarFacts.merge(base, local, remote, new ArrayList<>(), true).joined.isEmpty());
    }
}
