package com.weave.project.entity.enums;

/** 화면 "판단 역할" 표시값 — 기준 적용 / 검토 중 / 참고 */
public enum DocumentRoleDisplay {
    /** 기준 적용: BASELINE + 승인(APPROVED) */
    APPLIED,
    /** 검토 중: BASELINE + 초안(DRAFT) */
    UNDER_REVIEW,
    /** 참고: REFERENCE */
    REFERENCE;

    public static DocumentRoleDisplay of(JudgmentRole role, DocumentApprovalStatus approvalStatus) {
        if (role == JudgmentRole.REFERENCE) {
            return REFERENCE;
        }
        return approvalStatus == DocumentApprovalStatus.APPROVED ? APPLIED : UNDER_REVIEW;
    }
}
