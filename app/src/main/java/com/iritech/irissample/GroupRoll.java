package com.iritech.irissample;

import android.graphics.Bitmap;
import java.util.*;

/**
 * Review list collected over several group photos. Memory only; nothing is attendance until the
 * lecturer saves or the student passes individual verification.
 */
final class GroupRoll {
    static final int CLEAR_PHOTOS = 2;

    static final class Entry {
        final String id;
        String name;
        Bitmap face, reference;
        private int clearPhotos;
        private Boolean choice;
        private Entry(String id) { this.id = id; }
        /** Clear in at least two photos and comparable against a registration photo. */
        boolean sure() { return clearPhotos >= CLEAR_PHOTOS && reference != null; }
        boolean checked() { return choice != null ? choice : sure(); }
        void choose(boolean checked) { choice = checked; }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    /** Call once per photo for each recognised student; repeats never add a second row. */
    Entry see(String id, String name, boolean clear, Bitmap face) {
        Entry entry = entries.get(id);
        if (entry == null) entries.put(id, entry = new Entry(id));
        entry.name = name;
        if (face != null && (clear || entry.face == null)) entry.face = face;
        if (clear) entry.clearPhotos++;
        return entry;
    }
    void remove(String id) { entries.remove(id); }
    void clear() { entries.clear(); }
    boolean contains(String id) { return entries.containsKey(id); }
    List<Entry> entries() { return new ArrayList<>(entries.values()); }
    List<String> checkedIds() {
        List<String> ids = new ArrayList<>();
        for (Entry entry : entries.values()) if (entry.checked()) ids.add(entry.id);
        return ids;
    }
}
