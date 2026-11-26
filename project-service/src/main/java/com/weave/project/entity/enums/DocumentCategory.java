package com.weave.project.entity.enums;

/** 화면 "등록된 문서 불러오기" 분류 탭. 저장하지 않고 문서 유형에서 정한다 */
public enum DocumentCategory {
    /** 계약 · 범위 */
    CONTRACT_SCOPE,
    /** 기획 · 명세 */
    PLANNING_SPEC,
    /** 견적 · 비용 */
    ESTIMATE_COST,
    /** 합의 · 승인 */
    AGREEMENT_APPROVAL,
    /** 기타 (전체 탭에서만 보임) */
    OTHER
}
