package com.weave.scope.entity.enums;

/**
 * 범위 판단 — pm_judgment.scope_status (ERD v0.6)
 */
public enum ScopeStatus {
    IN_SCOPE,      // 기존 범위 내
    OUT_OF_SCOPE,  // 범위 밖 가능성
    UNCLEAR        // 판단 보류 (근거 부족·충돌로 불명확)
}
