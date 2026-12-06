package com.iritech.irissample;

import java.util.Map;

/** Authoritative online aggregate; never derives session statistics from legacy history. */
final class DashboardSessionSummary {
    String scope, actor_id, denominator;
    Long total_sessions, opened_sessions, eligible_entries, present_entries;
    Map<String, Long> states, counts;
    Double present_percent;

    void validate(String actor, boolean global) {
        if (actor == null || !actor.equals(actor_id) || !(global ? "GLOBAL" : "OWNED").equals(scope)
                || !"FIRST_OPEN_ROSTER_ALL_STATUSES".equals(denominator)) throw new SecurityException();
        long total = positive(total_sessions), opened = positive(opened_sessions);
        long eligible = positive(eligible_entries), present = positive(present_entries);
        long draft = count(states, "DRAFT"), open = count(states, "OPEN"), closed = count(states, "CLOSED");
        long onTime = count(counts, "ON_TIME"), late = count(counts, "LATE");
        if (total != add(add(draft, open), closed)
                || opened != add(open, closed)
                || present != add(onTime, late)
                || eligible != add(add(add(add(onTime, late),
                    count(counts, "ABSENT")), count(counts, "EXCUSED")), count(counts, "UNRECORDED")))
            throw new IllegalArgumentException("Inconsistent dashboard");
        if (eligible == 0 ? present_percent != null : present_percent == null
                || Double.isNaN(present_percent) || Double.isInfinite(present_percent)
                || Math.abs(present_percent - 100.0 * present / eligible) > 0.011)
            throw new IllegalArgumentException("Invalid percentage");
    }

    private static long add(long first, long second) {
        if (first > Long.MAX_VALUE - second) throw new IllegalArgumentException("Count overflow");
        return first + second;
    }

    private static long positive(Long value) {
        if (value == null || value < 0) throw new IllegalArgumentException("Missing count");
        return value;
    }
    private static long count(Map<String, Long> values, String key) {
        return positive(values == null ? null : values.get(key));
    }
}
