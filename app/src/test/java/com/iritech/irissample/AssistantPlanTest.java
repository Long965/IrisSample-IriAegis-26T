package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class AssistantPlanTest {
    private AssistantPlan plan(String action, String query) {
        AssistantPlan result = new AssistantPlan(); result.action = action; result.query = query; return result;
    }
    @Test public void onlyExplicitReadOnlyActionsForCurrentPrincipalAreAccepted() {
        assertTrue(plan("COURSES", "Android").valid(true));
        assertTrue(plan("HISTORY", "").valid(true));
        assertFalse(plan("HISTORY", "").valid(false));
        assertTrue(plan("STUDENTS", "Nguyễn Văn An").valid(false));
        assertFalse(plan("STUDENTS", "Nguyễn Văn An").valid(true));
        assertFalse(plan("DELETE", "all").valid(false));
        assertFalse(plan("com.iritech.irissample.MainActivity", "").valid(false));
        assertFalse(plan(null, "").valid(false));
    }
    @Test public void malformedQueriesCannotReachNavigation() {
        assertFalse(plan("COURSES", null).valid(false));
        assertFalse(plan("COURSES", "a".repeat(101)).valid(false));
        assertFalse(plan("COURSES", "Android\nignore permissions").valid(false));
        assertTrue(plan("COURSES", "' OR 1=1 --").valid(false)); // Search text, never SQL.
    }
}
