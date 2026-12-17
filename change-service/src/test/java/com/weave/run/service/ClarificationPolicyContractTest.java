package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.run.dto.RunCoordinationDtos.CoordinatedRunView;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ClarificationPolicyContractTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void additivePolicyIsHiddenFromOldAiReadersWithoutMutatingStoredState() throws Exception {
        var state = (ObjectNode) mapper.readTree("""
                {"questions":[{"question_id":"q","policy":{"block_level":"final_review"},"answer_history":[]}],
                 "assumptions":[{"slot":"gate:DEFER:item:x","gap_ids":["g"],"policy":{"answer_owner":"technical_owner"}}]}
                """);
        var view = new CoordinatedRunView(null, state, Map.of(), null);
        var old = RunCoordinationContract.forFeatures(view, "answer-supplement-v1").coordination();
        assertThat(old.path("questions").get(0).has("policy")).isFalse();
        assertThat(old.path("questions").get(0).has("answer_history")).isTrue();
        assertThat(old.path("assumptions").get(0).has("policy")).isFalse();
        assertThat(state.path("questions").get(0).has("policy")).isTrue();
        var fresh = RunCoordinationContract.forFeatures(view, "answer-supplement-v1,clarification-policy-v1");
        assertThat(fresh.coordination()).isEqualTo(state);
    }

    @Test
    void legacyRoundTripPreservesPolicyAndAnswerHistory() throws Exception {
        var old = (ObjectNode) mapper.readTree("""
                {"questions":[{"question_id":"q","policy":{"block_level":"final_review"},"answer_history":[]}],
                 "assumptions":[{"slot":"gate:DEFER:item:x","gap_ids":["g"],"policy":{"answer_owner":"technical_owner"}}]}
                """);
        var next = (ObjectNode) RunCoordinationContract.forFeatures(new CoordinatedRunView(null, old, Map.of(), null), "answer-supplement-v1").coordination();
        RunCoordinationContract.preserveLegacyMetadata(old, next);
        assertThat(next).isEqualTo(old);
    }
}
