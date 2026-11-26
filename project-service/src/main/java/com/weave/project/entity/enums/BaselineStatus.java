package com.weave.project.entity.enums;

/** 기준선 상태 (baseline.baseline_status) */
public enum BaselineStatus {
    /** 현재 기준선 (프로젝트에 하나) */
    ACTIVE,
    /** 새 기준선으로 대체됨 */
    SUPERSEDED,
    /** 화면 "기준 종료/삭제" — 지우지 않고 종료. 다음에 문서를 넣으면 새 기준선이 시작된다 */
    ENDED
}
