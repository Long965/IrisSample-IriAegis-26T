package com.iritech.irissample;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Local ranked search, not a language model. Never interprets text as executable code. */
final class SmartSearchEngine {
    enum Kind { FUNCTION, COURSE, STUDENT }
    static final class Entry {
        final Kind kind;
        final String id, title, detail, keywords;
        Entry(Kind kind, String id, String title, String detail, String keywords) {
            this.kind = kind; this.id = id; this.title = title;
            this.detail = detail; this.keywords = keywords;
        }
    }
    static final class Match {
        final Entry entry;
        final int score;
        Match(Entry entry, int score) { this.entry = entry; this.score = score; }
    }

    static String normalize(String value) {
        return VietnameseStringUtils.stripAccents(value == null ? "" : value.toLowerCase(Locale.ROOT))
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll(" +", " ");
    }

    static List<Match> search(List<Entry> entries, String input) {
        if (input == null || input.length() > 200) return Collections.emptyList();
        String query = normalize(input);
        boolean student = query.matches("^(tim |tim kiem |xem |mo )?sinh vien .+");
        boolean course = query.matches("^(tim |tim kiem |xem |mo )?(mon hoc|mon|lop hoc) .+");
        String words = query.replaceFirst("^(tim kiem|tim|xem|mo)( cho toi| giup toi)? ", "")
                .replaceFirst("^(mon hoc|mon|lop hoc|sinh vien) ", "");
        List<Match> matches = new ArrayList<>();
        for (Entry entry : entries) {
            if (student && entry.kind != Kind.STUDENT || course && entry.kind != Kind.COURSE) continue;
            String source = normalize(entry.title + " " + entry.id + " " + entry.keywords);
            int score = score(source, entry.kind == Kind.FUNCTION ? query : words);
            if (query.isEmpty() && entry.kind != Kind.FUNCTION) continue;
            if (score > 0) matches.add(new Match(entry, score));
        }
        Collections.sort(matches, new Comparator<Match>() {
            @Override public int compare(Match left, Match right) {
                int score = Integer.compare(right.score, left.score);
                if (score != 0) return score;
                int title = normalize(left.entry.title).compareTo(normalize(right.entry.title));
                return title != 0 ? title : left.entry.id.compareTo(right.entry.id);
            }
        });
        return matches;
    }

    private static int score(String source, String query) {
        if (query.isEmpty()) return 1;
        if (source.equals(query)) return 1000;
        if (source.contains(query)) return 900;
        int score = 0;
        String[] tokens = source.split(" ");
        for (String word : query.split(" ")) {
            int best = 0;
            for (String token : tokens) {
                if (token.equals(word)) best = Math.max(best, 80);
                else if (word.length() >= 2 && token.startsWith(word)) best = Math.max(best, 60);
                else if (word.length() >= 4 && word.length() <= 64 && oneEdit(word, token))
                    best = Math.max(best, 30);
            }
            if (best == 0) return 0;
            score += best;
        }
        return Math.min(800, score);
    }

    private static boolean oneEdit(String left, String right) {
        if (Math.abs(left.length() - right.length()) > 1) return false;
        int i = 0, j = 0, edits = 0;
        while (i < left.length() && j < right.length()) {
            if (left.charAt(i) == right.charAt(j)) { i++; j++; continue; }
            if (++edits > 1) return false;
            if (left.length() >= right.length()) i++;
            if (right.length() >= left.length()) j++;
        }
        return edits + left.length() - i + right.length() - j <= 1;
    }
}
