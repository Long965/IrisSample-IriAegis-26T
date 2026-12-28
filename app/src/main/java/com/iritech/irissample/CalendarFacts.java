package com.iritech.irissample;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.*;

/** Three-way merge. Each slot and exemption is an independent set member. */
final class CalendarFacts {
    final Set<String> sessions = new TreeSet<>(), ignored = new TreeSet<>();
    final Map<String,String> joined = new TreeMap<>();
    final Map<String,Set<String>> excused = new TreeMap<>();

    private static Set<String> days(JSONArray array) throws JSONException {
        Set<String> result = new TreeSet<>();
        for (int i = 0; i < array.length(); i++) result.add(array.getString(i));
        return result;
    }

    static CalendarFacts read(JSONObject data) throws JSONException {
        CalendarFacts facts = new CalendarFacts();
        facts.sessions.addAll(days(data.getJSONArray("sessions")));
        facts.ignored.addAll(days(data.getJSONArray("ignored")));
        JSONObject dates = data.getJSONObject("joined"), exemptions = data.getJSONObject("excused");
        for (Iterator<String> it = dates.keys(); it.hasNext();) {
            String id = it.next();
            facts.joined.put(id, dates.getString(id));
        }
        for (Iterator<String> it = exemptions.keys(); it.hasNext();) {
            String id = it.next();
            facts.excused.put(id, days(exemptions.getJSONArray(id)));
        }
        return facts;
    }

    JSONObject json() throws JSONException {
        JSONObject exemptions = new JSONObject();
        for (String id : excused.keySet()) exemptions.put(id, new JSONArray(excused.get(id)));
        return new JSONObject().put("sessions", new JSONArray(sessions)).put("ignored", new JSONArray(ignored))
                .put("joined", new JSONObject(joined)).put("excused", exemptions);
    }

    private static Set<String> mergeDays(Set<String> base, Set<String> local, Set<String> remote) {
        Set<String> result = new TreeSet<>(remote);
        for (String day : base) if (!local.contains(day)) result.remove(day);
        for (String day : local) if (!base.contains(day)) result.add(day);
        return result;
    }

    Set<String> exemptions(String id) {
        return excused.containsKey(id) ? excused.get(id) : Collections.emptySet();
    }

    static CalendarFacts merge(CalendarFacts base, CalendarFacts local, CalendarFacts remote,
                               List<String> conflicts, boolean preferLocal) {
        CalendarFacts out = new CalendarFacts();
        out.sessions.addAll(mergeDays(base.sessions, local.sessions, remote.sessions));
        out.ignored.addAll(mergeDays(base.ignored, local.ignored, remote.ignored));
        Set<String> students = new TreeSet<>();
        for (CalendarFacts f : Arrays.asList(base, local, remote)) {
            students.addAll(f.joined.keySet());
            students.addAll(f.excused.keySet());
        }
        for (String id : students) {
            Set<String> days = mergeDays(base.exemptions(id), local.exemptions(id), remote.exemptions(id));
            if (!days.isEmpty()) out.excused.put(id, days);
            String before = base.joined.get(id), here = local.joined.get(id), there = remote.joined.get(id);
            String value = there;
            if (!Objects.equals(before, here)) {
                if (Objects.equals(before, there) || Objects.equals(here, there)) value = here;
                else {
                    conflicts.add(id + "  ·  " + label(here) + " / " + label(there));
                    if (preferLocal) value = here;
                }
            }
            if (value != null) out.joined.put(id, value);
        }
        return out;
    }

    private static String label(String day) {
        if (day == null) return "Cả kỳ";
        return day.length() == 8
                ? day.substring(6) + "/" + day.substring(4, 6) + "/" + day.substring(0, 4)
                : day;
    }
}
