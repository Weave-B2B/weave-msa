package com.weave.run.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Monotonic question enrichment only. Answer mutations still require the atomic endpoint. */
final class QuestionBindings {
    private static final Map<String, Integer> LEVEL = Map.of("none", 0, "final_review", 1, "item", 2, "run", 3);
    private QuestionBindings() {}

    private static String key(JsonNode value) {
        StringBuilder result = new StringBuilder();
        value.asText("").toLowerCase(java.util.Locale.ROOT).codePoints()
                .filter(Character::isLetterOrDigit).forEach(result::appendCodePoint);
        return result.toString();
    }

    private static boolean covers(JsonNode larger, JsonNode smaller) {
        Set<JsonNode> values = new HashSet<>();
        larger.forEach(values::add);
        for (JsonNode value : smaller) if (!values.contains(value)) return false;
        return true;
    }

    private static JsonNode source(JsonNode question) {
        ObjectNode source = ((ObjectNode) question).objectNode();
        for (String field : java.util.List.of("question_id", "gap_ids", "item_ids", "stage", "blocking", "policy"))
            source.set(field, question.path(field).deepCopy());
        source.put("slot", question.path("slot").isTextual() ? question.path("slot").asText() : question.path("field").asText());
        source.put("required", !"none".equals(question.path("policy").path("block_level").asText()));
        return source;
    }

    private static boolean retained(JsonNode original, JsonNode bindings) {
        for (JsonNode candidate : bindings) {
            ObjectNode before = original.deepCopy(), after = candidate.deepCopy();
            before.remove("gap_ids"); after.remove("gap_ids");
            if (before.equals(after) && covers(candidate.path("gap_ids"), original.path("gap_ids"))) return true;
        }
        return false;
    }

    static boolean canReplace(JsonNode previous, JsonNode current, JsonNode oldState) {
        if (current == null || !previous.path("policy").isObject() || !current.path("policy").isObject()
                || current.path("bindings").isEmpty()) return false;
        JsonNode oldPolicy = previous.path("policy"), policy = current.path("policy");
        if (!key(oldPolicy.path("information_need")).equals(key(policy.path("information_need")))
                || !previous.path("target").equals(current.path("target"))
                || !oldPolicy.path("answer_owner").equals(policy.path("answer_owner"))) return false;
        if ("resolved".equals(previous.path("status").asText())) {
            for (String field : java.util.List.of("status", "answer", "disposition", "answer_history"))
                if (!previous.path(field).equals(current.path(field))) return false;
        } else if (!"open".equals(current.path("status").asText())) {
            JsonNode original = null;
            for (JsonNode q : oldState.path("questions"))
                if (q.path("question_id").equals(current.path("question_id"))) original = q;
            if (original == null || !"resolved".equals(original.path("status").asText())
                    || !"provided".equals(original.path("disposition").asText())
                    || !original.path("answer").equals(current.path("answer"))) return false;
        }
        if (previous.path("bindings").isArray() && !previous.path("bindings").isEmpty()) {
            for (JsonNode origin : previous.path("bindings")) if (!retained(origin, current.path("bindings"))) return false;
        } else {
            if (!retained(source(previous), current.path("bindings"))) return false;
        }
        for (String field : java.util.List.of("gap_ids", "item_ids", "basis_refs"))
            if (!covers(current.path(field), previous.path(field))) return false;
        for (String field : java.util.List.of("affected_stages", "affected_outputs"))
            if (!covers(policy.path(field), oldPolicy.path(field))) return false;
        if (LEVEL.getOrDefault(policy.path("block_level").asText(), -1)
                < LEVEL.getOrDefault(oldPolicy.path("block_level").asText(), 99)) return false;
        if (!oldPolicy.path("assumption_allowed").asBoolean() && policy.path("assumption_allowed").asBoolean()) return false;
        if (!covers(current.path("evidence"), previous.path("evidence"))) return false;
        for (JsonNode evidenceList : previous.path("choice_evidence"))
            if (!covers(current.path("evidence"), evidenceList)) return false;
        return true;
    }

    static boolean validBindings(JsonNode question) {
        if (!question.has("bindings")) return true;
        JsonNode policy = question.path("policy");
        Set<String> unique = new HashSet<>();
        for (JsonNode b : question.path("bindings")) {
            JsonNode p = b.path("policy");
            if (b.path("question_id").asText().isBlank() || b.path("slot").asText().isBlank()
                    || !Set.of("agent1", "agent2", "agent3").contains(b.path("stage").asText())
                    || !p.path("answer_owner").equals(policy.path("answer_owner"))
                    || !LEVEL.containsKey(p.path("block_level").asText())
                    || !covers(question.path("item_ids"), b.path("item_ids"))
                    || !covers(question.path("gap_ids"), b.path("gap_ids"))
                    || !covers(policy.path("affected_stages"), p.path("affected_stages"))
                    || !covers(policy.path("affected_outputs"), p.path("affected_outputs"))
                    || b.path("blocking").asBoolean() != Set.of("item", "run").contains(p.path("block_level").asText())
                    || b.path("required").asBoolean() != !"none".equals(p.path("block_level").asText())
                    || !unique.add(b.toString())
                    || LEVEL.getOrDefault(policy.path("block_level").asText(), -1) < LEVEL.get(p.path("block_level").asText())) return false;
        }
        return !question.path("bindings").isEmpty();
    }
}
