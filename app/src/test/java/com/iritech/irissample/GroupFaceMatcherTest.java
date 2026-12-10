package com.iritech.irissample;

import org.junit.Test;
import java.util.*;
import com.iritech.irissample.database.face.Mbf512Candidate;
import static org.junit.Assert.*;

public class GroupFaceMatcherTest {
    private float[] vector(int index) { float[] result = new float[512]; result[index]=1; return result; }
    @Test public void uniqueCandidatesMatchButRepeatedIdentityAndAmbiguityAreRejected() {
        List<Mbf512Candidate> roster = Arrays.asList(new Mbf512Candidate("A","A",vector(0)), new Mbf512Candidate("B","B",vector(1)));
        var unique = GroupFaceMatcher.match(Arrays.asList(vector(0), vector(1)), roster);
        assertEquals("A", unique.get(0).studentId); assertEquals("B", unique.get(1).studentId);
        assertEquals(1d, unique.get(0).similarity, .0001);
        var duplicate = GroupFaceMatcher.match(Arrays.asList(vector(0), vector(0)), roster);
        assertNull(duplicate.get(0).studentId); assertNull(duplicate.get(1).studentId);
        assertTrue(duplicate.get(0).ambiguous);
        var ambiguous = GroupFaceMatcher.match(Collections.singletonList(vector(0)), Arrays.asList(
                new Mbf512Candidate("A","A",vector(0)), new Mbf512Candidate("B","B",vector(0))));
        assertTrue(ambiguous.get(0).ambiguous);
    }
    @Test public void missingReferencesUnknownFacesAndTooManyFacesDoNotProduceIdentity() {
        assertNull(GroupFaceMatcher.match(Collections.singletonList(vector(0)), Collections.emptyList()).get(0).studentId);
        assertNull(GroupFaceMatcher.match(Collections.singletonList(null), Collections.emptyList()).get(0).studentId);
        assertThrows(IllegalArgumentException.class, () -> GroupFaceMatcher.match(
                Arrays.asList(vector(0),vector(0),vector(0),vector(0),vector(0),vector(0)), Collections.emptyList()));
    }

    @org.junit.Test public void closeRunnerUpLeavesTooSmallAMarginForAutomaticSaving() {
        float[] query = new float[512], best = new float[512], near = new float[512];
        query[0] = 1;
        // Cosine to the query: 0.41 (accepted) and 0.39 (just below the match threshold).
        best[0] = .41f; best[1] = (float) Math.sqrt(1 - .41 * .41);
        near[0] = .39f; near[2] = (float) Math.sqrt(1 - .39 * .39);
        GroupFaceMatcher.Match match = GroupFaceMatcher.match(java.util.Collections.singletonList(query),
                java.util.Arrays.asList(new com.iritech.irissample.database.face.Mbf512Candidate("A", "A", best),
                        new com.iritech.irissample.database.face.Mbf512Candidate("B", "B", near))).get(0);
        org.junit.Assert.assertEquals("A", match.studentId);
        org.junit.Assert.assertTrue(match.margin < LiveGroupActivity.AUTO_MARGIN);
    }
}
