package com.weave.project.entity.enums;

/** 문서 검토 문제 후보의 담당자 표시 (#127). 후보는 최종 판정이 아니다 */
public enum FindingHandlingStatus {
    UNREVIEWED,  // 아직 보지 않음
    CONFIRMED,   // 확인함
    NO_ISSUE,    // 문제 없음
    FOLLOW_UP    // 후속 필요
}
