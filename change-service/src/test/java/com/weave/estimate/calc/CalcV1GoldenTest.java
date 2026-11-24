package com.weave.estimate.calc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.estimate.dto.CalculationDtos.PricingRequest;
import com.weave.estimate.dto.CalculationDtos.ScheduleRequest;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Backend 공식 계산기의 골든 벡터. AI Server는 공식 대신 Backend 계약과 응답을 검증한다.
 * expected에 적힌 필드만 비교한다.
 */
class CalcV1GoldenTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonNode GOLDEN = load();

    private static JsonNode load() {
        try (InputStream in = CalcV1GoldenTest.class.getResourceAsStream("/calc/calc_v1_golden.json")) {
            return MAPPER.readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static PricingRequest request(JsonNode c) throws Exception {
        ObjectNode node = MAPPER.createObjectNode();
        node.set("rate_card", GOLDEN.path("rate_cards").path(c.path("rate_card").asText()));
        node.set("policy", GOLDEN.path("policies").path(c.path("policy").asText()));
        node.set("lines", c.path("lines"));
        if (c.has("adjustments")) node.set("adjustments", c.path("adjustments"));
        if (c.has("previous")) node.set("previous", c.path("previous"));
        return MAPPER.treeToValue(node, PricingRequest.class);
    }

    private static void assertSubset(JsonNode expected, JsonNode actual, String path) {
        if (expected.isObject()) {
            assertThat(actual != null && actual.isObject()).as(path + " is object").isTrue();
            for (Map.Entry<String, JsonNode> entry : expected.properties()) {
                assertThat(actual.has(entry.getKey())).as(path + "." + entry.getKey() + " exists").isTrue();
                assertSubset(entry.getValue(), actual.get(entry.getKey()), path + "." + entry.getKey());
            }
        } else if (expected.isArray()) {
            assertThat(actual != null && actual.isArray() && actual.size() == expected.size()).as(path + " size").isTrue();
            for (int i = 0; i < expected.size(); i++) assertSubset(expected.get(i), actual.get(i), path + "[" + i + "]");
        } else if (expected.isNumber()) {
            assertThat(actual != null && actual.isNumber()).as(path + " is number").isTrue();
            assertThat(actual.decimalValue()).as(path).isEqualByComparingTo(expected.decimalValue());
        } else {
            assertThat(actual).as(path).isEqualTo(expected);
        }
    }

    @TestFactory
    @DisplayName("금액 골든 벡터")
    List<DynamicTest> pricing() {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode c : GOLDEN.path("pricing_cases")) {
            tests.add(DynamicTest.dynamicTest(c.path("name").asText(), () -> assertSubset(c.path("expected"),
                    MAPPER.valueToTree(PricingCalculator.calculate(request(c))), "$")));
        }
        return tests;
    }

    @TestFactory
    @DisplayName("금액 입력 오류는 보정하지 않고 거부")
    List<DynamicTest> pricingErrors() {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode c : GOLDEN.path("pricing_error_cases")) {
            tests.add(DynamicTest.dynamicTest(c.path("name").asText(), () -> {
                PricingRequest request = request(c);
                assertThatThrownBy(() -> PricingCalculator.calculate(request))
                        .isInstanceOf(CalculationInputException.class);
            }));
        }
        return tests;
    }

    @TestFactory
    @DisplayName("일정(소요 영업일·남은 영업일) 골든 벡터")
    List<DynamicTest> schedule() {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode c : GOLDEN.path("schedule_cases")) {
            tests.add(DynamicTest.dynamicTest(c.path("name").asText(), () -> assertSubset(c.path("expected"),
                    MAPPER.valueToTree(BusinessDayCalculator.calculate(
                            MAPPER.treeToValue(c.path("request"), ScheduleRequest.class))), "$")));
        }
        return tests;
    }
}
