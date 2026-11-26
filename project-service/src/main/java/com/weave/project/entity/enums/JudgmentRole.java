package com.weave.project.entity.enums;

/**
 * 기준선 문서의 판단 역할 (baseline_document.judgment_role).
 * 화면의 "검토 중"은 저장하지 않고, BASELINE이면서 문서 버전이 초안(DRAFT)일 때로 보여준다 ({@link DocumentRoleDisplay}).
 */
public enum JudgmentRole {
    /** 변경 요청 판단 기준으로 사용 */
    BASELINE,
    /** 참고용 */
    REFERENCE
}
