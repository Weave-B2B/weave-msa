package com.weave.changerequest.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class ItemIntentsTest {

    @ParameterizedTest(name = "{0}/{1} → 판정 {2}, ② 입력 {3}")
    @DisplayName("범위 판정 대상: item_type·intent 공용 규칙, intent 없는 이전 항목은 기존 동작 (#127)")
    @CsvSource(nullValues = "null", value = {
            "function, change_request, true, true",
            "function, confirmation, true, true",
            "function, defect, true, true",
            "function, issue_report, true, true",
            "function, inform, false, false",
            "function, estimate_request, false, false",
            "function, status_check, false, false",
            "deadline, schedule, false, false",
            "question, confirmation, true, true",
            "deadline, confirmation, false, false",
            "dependency, confirmation, false, false",
            "constraint, inform, false, false",
            "function, null, true, true",
            "question, null, false, false",
            "deadline, null, false, false",
            "etc, null, true, false",
    })
    void scopeTarget(String type, String intent, boolean scope, boolean analysis) {
        assertThat(ItemIntents.isScopeTarget(type, intent)).isEqualTo(scope);
        assertThat(ItemIntents.isAnalysisTarget(type, intent)).isEqualTo(analysis);
    }

    @ParameterizedTest(name = "{0}/{1} → 회신 {2}")
    @DisplayName("PM 회신이 필요한 항목: 진행 현황·일정 조율·가격 문의, 범위 판정 대상이 아닌 확인문의 (#147)")
    @CsvSource(nullValues = "null", value = {
            "deadline, schedule, true", "function, status_check, true", "function, estimate_only, true",
            "deadline, confirmation, true", "dependency, confirmation, true", "function, confirmation, false",
            "function, change_request, false", "constraint, inform, false", "function, null, false",
    })
    void needsReply(String type, String intent, boolean expected) {
        assertThat(ItemIntents.needsReply(type, intent)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @DisplayName("사람이 추가한 항목의 기본 intent")
    @CsvSource(nullValues = "null", value = {
            "function, change_request", "deadline, inform", "constraint, inform", "dependency, inform", "question, null",
    })
    void defaultIntent(String type, String expected) {
        assertThat(ItemIntents.defaultIntent(type)).isEqualTo(expected);
    }
}
