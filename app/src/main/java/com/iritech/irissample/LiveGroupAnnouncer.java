package com.iritech.irissample;

import java.util.*;

/** Decides what automatic mode says: thanks when everyone passed, otherwise only who did not. */
final class LiveGroupAnnouncer {
    static final long FAIL_MS = 10000, GONE_MS = 4000, SEEN_MS = 1000;

    static final class Speech {
        final boolean thanks, unknown;
        final List<String> failed;
        Speech(boolean thanks, List<String> failed, boolean unknown) {
            this.thanks = thanks; this.failed = failed; this.unknown = unknown;
        }
    }
    private static final class Waiting {
        String name; long first, since, last;
    }
    private final Map<String, Waiting> waiting = new LinkedHashMap<>();
    private final Set<String> thanked = new HashSet<>(), ignored = new HashSet<>();
    private long unknownSince = -1;

    void clear() { waiting.clear(); thanked.clear(); ignored.clear(); unknownSince = -1; }
    /** A cancelled name is not called again. */
    void ignore(String id) { ignored.add(id); waiting.remove(id); }

    /** visible maps confidently identified students to names; strangers counts the other faces. */
    Speech frame(Map<String, String> visible, int strangers, Set<String> recorded, long now) {
        boolean allDone = !visible.isEmpty() && strangers == 0, someoneNew = false;
        for (Map.Entry<String, String> face : visible.entrySet()) {
            String id = face.getKey();
            if (recorded.contains(id)) { someoneNew |= !thanked.contains(id); continue; }
            allDone = false;
            if (ignored.contains(id)) continue;
            Waiting w = waiting.get(id);
            if (w == null) { w = new Waiting(); w.first = w.since = now; waiting.put(id, w); }
            w.name = face.getValue(); w.last = now;
        }
        waiting.keySet().removeAll(recorded);
        if (allDone && someoneNew) {
            thanked.addAll(visible.keySet()); waiting.clear(); unknownSince = -1;
            return new Speech(true, Collections.<String>emptyList(), false);
        }
        List<String> failed = new ArrayList<>();
        Iterator<Waiting> each = waiting.values().iterator();
        while (each.hasNext()) {
            Waiting w = each.next();
            if (now - w.last >= GONE_MS) {
                if (w.last - w.first >= SEEN_MS) failed.add(w.name);
                each.remove();
            } else if (w.last == now && now - w.since >= FAIL_MS) {
                failed.add(w.name); w.since = now;
            }
        }
        if (strangers == 0) unknownSince = -1;
        else if (unknownSince < 0) unknownSince = now;
        boolean unknown = unknownSince >= 0 && now - unknownSince >= FAIL_MS;
        if (unknown) unknownSince = now;
        return failed.isEmpty() && !unknown ? null : new Speech(false, shortNames(failed), unknown);
    }

    /** One name is read in full; several are read by given name, plus the middle name if shared. */
    static List<String> shortNames(List<String> names) {
        if (names.size() < 2) return names;
        List<String> result = new ArrayList<>();
        for (String name : names) {
            int shared = 0;
            for (String other : names) if (last(other, 1).equalsIgnoreCase(last(name, 1))) shared++;
            result.add(last(name, shared > 1 ? 2 : 1));
        }
        return result;
    }
    private static String last(String name, int words) {
        String[] parts = name.trim().split("\\s+");
        return String.join(" ", Arrays.copyOfRange(parts, Math.max(0, parts.length - words), parts.length));
    }
}
