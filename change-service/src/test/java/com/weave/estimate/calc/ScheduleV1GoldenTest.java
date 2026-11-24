package com.weave.estimate.calc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** 일정 계산기 골든 벡터. 첫 사례는 AI 저장소의 손으로 배정한 샘플(schedule-v1-sample.json)이다. */
class ScheduleV1GoldenTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonNode GOLDEN = load();

    private static JsonNode load() {
        try (InputStream in = ScheduleV1GoldenTest.class.getResourceAsStream("/calc/schedule_v1_golden.json")) {
            return MAPPER.readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static ScheduleCalculationResult run(JsonNode request) throws Exception {
        return ScheduleCalculator.calculate(MAPPER.treeToValue(request, ScheduleCalculationRequest.class));
    }

    private static void assertSubset(JsonNode expected, JsonNode actual, String path) {
        if (expected.isObject()) {
            assertThat(actual != null && actual.isObject()).as(path + " is object").isTrue();
            expected.properties().forEach(e -> {
                assertThat(actual.has(e.getKey())).as(path + "." + e.getKey() + " exists").isTrue();
                assertSubset(e.getValue(), actual.get(e.getKey()), path + "." + e.getKey());
            });
        } else if (expected.isArray()) {
            assertThat(actual != null && actual.isArray()).as(path + " is array").isTrue();
            assertThat(actual.size()).as(path + " size").isEqualTo(expected.size());
            for (int i = 0; i < expected.size(); i++) assertSubset(expected.get(i), actual.get(i), path + "[" + i + "]");
        } else {
            assertThat(actual).as(path).isEqualTo(expected);
        }
    }

    @TestFactory
    @DisplayName("일정 골든 벡터")
    List<DynamicTest> cases() {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode c : GOLDEN.path("cases")) {
            tests.add(DynamicTest.dynamicTest(c.path("name").asText(), () ->
                    assertSubset(c.path("expected"), MAPPER.valueToTree(run(c.path("request"))), "$")));
        }
        return tests;
    }

    @TestFactory
    @DisplayName("일정 입력 오류는 보정하지 않고 거부")
    List<DynamicTest> errors() {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode c : GOLDEN.path("error_cases")) {
            tests.add(DynamicTest.dynamicTest(c.path("name").asText(), () ->
                    assertThatThrownBy(() -> run(c.path("request"))).isInstanceOf(CalculationInputException.class)));
        }
        return tests;
    }

    @Test
    @DisplayName("모든 사례에서 배정은 담당자 하루 가용 시간·근무일·선행 조건을 지키고 작업 시간을 모두 채운다")
    void allocationsRespectCapacityCalendarAndDependencies() throws Exception {
        for (JsonNode c : GOLDEN.path("cases")) {
            ScheduleCalculationRequest request = MAPPER.treeToValue(c.path("request"), ScheduleCalculationRequest.class);
            ScheduleCalculationResult result = ScheduleCalculator.calculate(request);
            for (var plan : List.of(result.baseline(), result.changed())) {
                Map<String, String> owner = new HashMap<>();
                Map<String, BigDecimal> required = new HashMap<>();
                plan.tasks().forEach(t -> {
                    owner.put(t.id(), t.person());
                    required.put(t.id(), new BigDecimal(t.hours()));
                });
                Map<String, BigDecimal> perPersonDay = new HashMap<>();
                Map<String, BigDecimal> filled = new HashMap<>();
                for (var a : plan.allocations()) {
                    String person = owner.get(a.taskId());
                    var limit = request.people().stream().filter(p -> p.id().equals(person)).findFirst().orElseThrow()
                            .dailyHours().max(BigDecimal.valueOf(24).min(BigDecimal.valueOf(24)));
                    BigDecimal sum = perPersonDay.merge(person + a.date(), new BigDecimal(a.hours()), BigDecimal::add);
                    assertThat(sum).as(c.path("name").asText() + " " + person + " " + a.date()).isLessThanOrEqualTo(limit);
                    filled.merge(a.taskId(), new BigDecimal(a.hours()), BigDecimal::add);
                }
                required.forEach((id, hours) -> {
                    if (hours.signum() > 0) assertThat(filled.get(id)).as(id).isEqualByComparingTo(hours);
                });
                for (var t : plan.tasks()) {
                    for (String p : t.predecessors()) {
                        var pred = plan.tasks().stream().filter(x -> x.id().equals(p)).findFirst().orElseThrow();
                        if (pred.end() != null && t.start() != null) {
                            assertThat(LocalDate.parse(t.start())).as(t.id() + " after " + p).isAfter(LocalDate.parse(pred.end()));
                        }
                    }
                }
            }
        }
    }
}
