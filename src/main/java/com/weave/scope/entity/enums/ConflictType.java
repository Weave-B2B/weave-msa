package com.weave.scope.entity.enums;

/**
 * 근거 충돌 유형 — item_evidence.conflict_type (ERD v0.6). 충돌이 없으면 NULL
 */
public enum ConflictType {
    VERSION_CONFLICT,       // 문서 버전 간 상충
    UNCONFIRMED_COMMITMENT  // 후속 약속 미확인
}
