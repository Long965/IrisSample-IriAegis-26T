package com.iritech.irissample;

import com.iritech.irissample.database.face.Mbf512Candidate;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Candidate suggestions only. No attendance authority and no change to the MBF threshold. */
final class GroupFaceMatcher {
    static final class Match {
        final String studentId, name;
        final boolean ambiguous;
        double similarity;
        /** Lead over the next student in the roster; automatic saving requires a clear one. */
        double margin = 2;
        Match(String id, String name, boolean ambiguous) {
            this.studentId = id; this.name = name; this.ambiguous = ambiguous;
        }
    }

    static List<Match> match(List<float[]> queries, List<Mbf512Candidate> roster) {
        if (queries == null || queries.size() > 5 || roster == null) throw new IllegalArgumentException();
        List<Match> result = new ArrayList<>();
        Map<String, Integer> occurrences = new HashMap<>();
        for (float[] query : queries) {
            Mbf512Candidate candidate = null;
            int accepted = 0;
            double score = 0, runnerUp = -1;
            if (Mbf512SimilarityCalculator.isValidEmbedding(query)) {
                for (Mbf512Candidate row : roster) {
                    if (row == null) continue;
                    if (Mbf512SimilarityCalculator.isMatch(query, row.getEmbeddingMbf512())) {
                        accepted++; candidate = row;
                        score = Mbf512SimilarityCalculator.calculateCosineSimilarity(query, row.getEmbeddingMbf512());
                    } else if (Mbf512SimilarityCalculator.isValidEmbedding(row.getEmbeddingMbf512()))
                        runnerUp = Math.max(runnerUp, Mbf512SimilarityCalculator.calculateCosineSimilarity(query, row.getEmbeddingMbf512()));
                }
            }
            if (accepted == 1) {
                result.add(new Match(candidate.studentId, candidate.fullName, false));
                result.get(result.size() - 1).similarity = score;
                if (runnerUp > -1) result.get(result.size() - 1).margin = score - runnerUp;
                Integer count = occurrences.get(candidate.studentId);
                occurrences.put(candidate.studentId, count == null ? 1 : count + 1);
            } else result.add(new Match(null, null, accepted > 1));
        }
        for (int i = 0; i < result.size(); i++) {
            Match row = result.get(i);
            if (row.studentId != null && occurrences.get(row.studentId) > 1)
                result.set(i, new Match(null, null, true));
        }
        return result;
    }
}
