package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.run.dto.RunCoordinationDtos.CoordinatedRunView;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QuestionBindingsTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private JsonNode fixture() throws Exception {
        try (var input = getClass().getResourceAsStream("/clarifier-question-bindings.json")) {
            return mapper.readTree(input);
        }
    }

    @Test void observedCrossAgentDuplicateCanBeReplacedLosslessly() throws Exception {
        var f = fixture();
        var merged = f.path("merged").path("questions").get(0);
        for (var old : f.path("old").path("questions")) assertThat(QuestionBindings.canReplace(old, merged, f.path("old"))).isTrue();
        assertThat(QuestionBindings.validBindings(merged)).isTrue();
        assertThat(merged.path("bindings")).hasSize(2);
        assertThat(merged.path("choices").get(0).asText()).isEqualTo("예");
        assertThat(merged.path("gap_ids")).hasSize(2);
        assertThat(merged.path("item_ids")).hasSize(2);
    }

    @Test void cannotFabricateAnAnswerThroughSaveCoordination() throws Exception {
        var f = fixture();
        ObjectNode merged = f.path("merged").path("questions").get(0).deepCopy();
        merged.put("status", "resolved").put("disposition", "provided").put("answer", "예");
        assertThat(QuestionBindings.canReplace(f.path("old").path("questions").get(0), merged, f.path("old"))).isFalse();
    }

    @Test void originalRequiredScopeCannotDisappearOrBecomeOptional() throws Exception {
        var f = fixture();
        ObjectNode merged = f.path("merged").path("questions").get(0).deepCopy();
        ((ObjectNode) merged.path("bindings").get(0).path("policy")).put("block_level", "none");
        assertThat(QuestionBindings.validBindings(merged)).isFalse();
        assertThat(QuestionBindings.canReplace(f.path("old").path("questions").get(0), merged, f.path("old"))).isFalse();
    }

    @Test void originalQuestionOwnerCannotChange() throws Exception {
        var f = fixture();
        ObjectNode merged = f.path("merged").path("questions").get(0).deepCopy();
        ((ObjectNode) merged.path("policy")).put("answer_owner", "pm");
        assertThat(QuestionBindings.validBindings(merged)).isFalse();
        assertThat(QuestionBindings.canReplace(f.path("old").path("questions").get(0), merged, f.path("old"))).isFalse();
    }

    @Test void legacyReadersDoNotSeeBindingsAndCannotEraseThemOnRoundTrip() throws Exception {
        var f = fixture();
        ObjectNode merged = f.path("merged").deepCopy();
        var view = new CoordinatedRunView(null, merged, Map.of(), null);
        var old = (ObjectNode) RunCoordinationContract.forFeatures(view, "answer-supplement-v1,clarification-policy-v1").coordination();
        assertThat(old.path("questions").get(0).has("bindings")).isFalse();
        RunCoordinationContract.preserveLegacyMetadata(merged, old);
        assertThat(old).isEqualTo(merged);
        var current = RunCoordinationContract.forFeatures(view, "answer-supplement-v1,clarification-policy-v1,question-bindings-v1");
        assertThat(current.coordination()).isEqualTo(merged);
    }
}
