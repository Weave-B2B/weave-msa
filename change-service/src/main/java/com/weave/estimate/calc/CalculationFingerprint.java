package com.weave.estimate.calc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.TreeMap;

/** Canonical JSON: numeric representations such as 1 and 1.0 have the same identity. */
public final class CalculationFingerprint {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private CalculationFingerprint() {}
    public static String hash(Object value) {
        try {
            var node = value instanceof JsonNode n ? n : JSON.valueToTree(value);
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    JSON.writeValueAsString(normalize(node)).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalArgumentException("Invalid calculation snapshot", e); }
    }
    private static Object normalize(JsonNode node) {
        if (node.isObject()) {
            var map = new TreeMap<String, Object>();
            node.properties().forEach(e -> map.put(e.getKey(), normalize(e.getValue())));
            return map;
        }
        if (node.isArray()) {
            var list = new ArrayList<Object>(); node.forEach(n -> list.add(normalize(n))); return list;
        }
        if (node.isNumber()) return node.decimalValue().stripTrailingZeros().toPlainString();
        if (node.isNull()) return null;
        if (node.isBoolean()) return node.booleanValue();
        return node.asText();
    }
}
