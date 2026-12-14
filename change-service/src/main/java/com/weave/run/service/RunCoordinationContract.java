package com.weave.run.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.run.dto.RunCoordinationDtos.CoordinatedRunView;
import java.util.Arrays;

/** Additive read capability; never remove authoritative metadata from storage. */
public final class RunCoordinationContract {
    public static final String HEADER = "X-Run-Coordination-Features";
    public static final String ANSWER_SUPPLEMENT = "answer-supplement-v1";
    private RunCoordinationContract() {}

    public static boolean supportsSupplement(String header) {
        return header != null && Arrays.stream(header.split(",")).map(String::trim).anyMatch(ANSWER_SUPPLEMENT::equals);
    }

    public static CoordinatedRunView legacyView(CoordinatedRunView view) {
        ObjectNode state = (ObjectNode) view.coordination().deepCopy();
        state.remove("question_hold");
        for (var q : state.path("questions")) ((ObjectNode) q).remove("answer_history");
        return new CoordinatedRunView(view.state(), state, view.executions(), view.reviewBundle());
    }

    public static void preserveLegacyMetadata(ObjectNode oldState, ObjectNode newState) {
        if (!newState.has("question_hold") && oldState.has("question_hold")) newState.set("question_hold", oldState.get("question_hold").deepCopy());
        if (!newState.has("conditional_item_ids") && oldState.has("conditional_item_ids")) newState.set("conditional_item_ids", oldState.get("conditional_item_ids").deepCopy());
        for (var q : newState.path("questions")) {
            for (var previous : oldState.path("questions")) {
                if (q.path("question_id").equals(previous.path("question_id"))
                        && !q.has("answer_history") && previous.has("answer_history")) {
                    ((ObjectNode) q).set("answer_history", previous.get("answer_history").deepCopy());
                }
            }
        }
    }

    public static void normalizeAddedDefaults(ObjectNode oldState, ObjectNode newState) {
        for (var q : newState.path("questions")) for (var previous : oldState.path("questions")) {
            if (!q.path("question_id").equals(previous.path("question_id"))) continue;
            if (!previous.has("answer_history") && q.path("answer_history").isNull()) ((ObjectNode) q).remove("answer_history");
            var history = q.path("answer_history");
            var oldHistory = previous.path("answer_history");
            if (history.isArray() && oldHistory.isArray() && history.size() == oldHistory.size()) {
                for (int i=0; i<history.size(); i++) for (String key : java.util.List.of("answer_id", "answered_at", "actor_member_id")) {
                    if (!oldHistory.get(i).has(key) && history.get(i).path(key).isNull()) ((ObjectNode) history.get(i)).remove(key);
                }
            }
        }
    }
}
