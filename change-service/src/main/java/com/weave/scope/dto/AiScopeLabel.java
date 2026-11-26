package com.weave.scope.dto;

/**
 * AI 범위 분석 라벨 — ai_analysis.result의 assessments[].label (AI 스키마 0.3.0 ScopeLabel)
 *
 * PM 판단(ScopeStatus)은 3개이고, AI 라벨에만 APPROVED_CHANGE가 있다. 집계에서는 IN_SCOPE와 같은 것으로 본다
 */
public enum AiScopeLabel {
    IN_SCOPE,         // 기존 범위 내
    OUT_OF_SCOPE,     // 범위 밖 가능성
    UNCLEAR,          // 근거 부족·충돌로 불명확
    APPROVED_CHANGE;  // 이미 변경합의된 내용 (재청구 금지)

    /** AI 값(in_scope 등 소문자)을 enum으로. 모르는 값이면 null */
    public static AiScopeLabel fromAiValue(String value) {
        if (value == null) {
            return null;
        }
        for (AiScopeLabel label : values()) {
            if (label.name().equalsIgnoreCase(value)) {
                return label;
            }
        }
        return null;
    }

    /** PM 판단과 비교할 때 쓰는 값. APPROVED_CHANGE는 IN_SCOPE */
    public ScopeStatus toScopeStatus() {
        return switch (this) {
            case IN_SCOPE, APPROVED_CHANGE -> ScopeStatus.IN_SCOPE;
            case OUT_OF_SCOPE -> ScopeStatus.OUT_OF_SCOPE;
            case UNCLEAR -> ScopeStatus.UNCLEAR;
        };
    }
}
