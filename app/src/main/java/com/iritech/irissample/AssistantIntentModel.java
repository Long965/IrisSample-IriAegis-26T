package com.iritech.irissample;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Small TF-IDF nearest-example intent classifier trained from synthetic Vietnamese examples.
 * Runs entirely in Java. It is not a generative/chat model or biometric model. */
final class AssistantIntentModel {
    private static final String[][] TRAINING = {
        {"PROFILE", "mở hồ sơ của tôi", "xem thông tin cá nhân", "tài khoản của mình", "vào trang cá nhân",
            "tôi muốn xem hồ sơ", "cho tôi xem tài khoản", "thông tin của tôi", "mở hồ sơ"},
        {"COURSES", "tìm môn", "tìm môn học", "tìm lớp học", "xem danh sách môn học",
            "các môn của tôi", "mở danh sách lớp", "tra cứu môn", "cho tôi tìm môn học"},
        {"STUDENTS", "tìm sinh viên", "tìm kiếm sinh viên", "tra cứu sinh viên", "xem danh sách sinh viên",
            "tìm sv", "mở danh sách sinh viên", "tìm sinh viên theo tên", "tra cứu mã sinh viên"},
        {"HISTORY", "xem lịch sử điểm danh", "mở lịch sử của tôi", "lịch sử điểm danh của mình",
            "cho tôi xem lịch sử", "vào trang lịch sử", "tra cứu lịch sử điểm danh", "lịch sử của tôi", "mở lịch sử"},
        {"RESULTS", "xem kết quả theo buổi", "kết quả điểm danh của tôi", "mở kết quả buổi học",
            "xem chuyên cần của tôi", "tình hình chuyên cần", "kết quả các buổi học", "xem kết quả", "mở chuyên cần"},
        {"EXPORT_HELP", "hướng dẫn xuất báo cáo", "làm sao xuất csv", "cách xuất báo cáo điểm danh",
            "xuất báo cáo ở đâu", "tôi muốn xuất báo cáo", "chỉ tôi cách xuất csv", "giúp tôi xuất báo cáo", "xuất csv"}
    };
    private final List<Map<String, Double>> vectors = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private final Map<String, Double> idf = new HashMap<>();

    AssistantIntentModel() {
        List<Set<String>> documents = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        for (String[] group : TRAINING) for (int i = 1; i < group.length; i++) {
            Set<String> features = features(group[i]);
            documents.add(features); labels.add(group[0]);
            for (String feature : features) {
                Integer count = counts.get(feature);
                counts.put(feature, count == null ? 1 : count + 1);
            }
        }
        for (String feature : counts.keySet())
            idf.put(feature, Math.log((documents.size() + 1.0) / (counts.get(feature) + 1.0)) + 1);
        for (Set<String> document : documents) vectors.add(vector(document));
    }

    AssistantPlan interpret(String text, boolean student) {
        AssistantPlan unknown = plan("CLARIFY", "");
        if (text == null || text.length() > 200) return unknown;
        String normalized = SmartSearchEngine.normalize(text);
        if (normalized.isEmpty() || normalized.matches(".*\\b(xoa|them|sua|doi|gui|reset|password|mat khau)\\b.*")
                || normalized.matches(".*\\bva (mo|xem|tim|xoa|gui)\\b.*")) return unknown;
        AssistantPlan command=AssistantCommandParser.parse(text,student);
        if(command!=null)return command;
        String entity = "";
        String classification = normalized;
        java.util.regex.Matcher named = java.util.regex.Pattern.compile(
                "^(?:toi muon |giup toi |cho toi )?(?:tim kiem|tim|tra cuu) (?:mon hoc|mon|lop hoc|sinh vien|sv) (.+)$")
                .matcher(normalized);
        if (named.matches()) {
            entity = named.group(1);
            classification = normalized.substring(0, named.start(1)).trim();
        }
        Map<String, Double> input = vector(features(classification));
        Map<String, Double> scores = new HashMap<>();
        for (int i = 0; i < vectors.size(); i++) {
            double score = 0;
            for (String feature : input.keySet()) score += input.get(feature) * weight(vectors.get(i), feature);
            String label = labels.get(i);
            scores.put(label, Math.max(weight(scores, label), score));
        }
        String best = "CLARIFY";
        double first = 0, second = 0;
        for (String label : scores.keySet()) {
            double score = scores.get(label);
            if (score > first) { second = first; first = score; best = label; }
            else second = Math.max(second, score);
        }
        // Conservative routing; similarity is not a calibrated probability.
        if (first < 0.62 || first - second < 0.12) return unknown;
        if ("HISTORY".equals(best) || "RESULTS".equals(best)) {
            if (!normalized.matches("(?:xem|mo|cho|toi|minh|muon|vao|trang|tra|cuu|lich|su|diem|danh|cua|ket|qua|theo|buoi|hoc|cac|chuyen|can|tinh|hinh| )+"))
                return unknown;
        }
        AssistantPlan result = plan(best, "COURSES".equals(best) || "STUDENTS".equals(best) ? entity : "");
        return result.valid(student) ? result : unknown;
    }

    private static AssistantPlan plan(String action, String query) {
        AssistantPlan result = new AssistantPlan(); result.action = action; result.query = query; return result;
    }

    private static Set<String> features(String text) {
        Set<String> result = new HashSet<>();
        String[] words = SmartSearchEngine.normalize(text).split(" ");
        for (int i = 0; i < words.length; i++) {
            if (!words[i].isEmpty()) result.add(words[i]);
            if (i > 0) result.add(words[i - 1] + " " + words[i]);
        }
        return result;
    }

    private Map<String, Double> vector(Set<String> features) {
        Map<String, Double> result = new HashMap<>();
        double norm = 0;
        for (String feature : features) {
            double weight = weight(idf, feature);
            result.put(feature, weight); norm += weight * weight;
        }
        norm = Math.sqrt(norm);
        if (norm > 0) for (String feature : result.keySet()) result.put(feature, result.get(feature) / norm);
        return result;
    }

    private static double weight(Map<String, Double> values, String key) {
        Double value = values.get(key);
        return value == null ? 0 : value;
    }
}
