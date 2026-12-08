package com.weave.changerequest.entity;

import java.util.List;

/** 변경 요청 진행 상태 중 코드에서 직접 다루는 값 */
public final class ProgressStatuses {

    public static final String CLOSED = "CLOSED";
    public static final String CANCELLED = "CANCELLED";
    /** 수집 메일이 변경요청이 아님 (#85). 목록·집계에서 기본 제외, 확정하면 초기 상태로 복원 */
    public static final String DISMISSED = "DISMISSED";

    /** 진행이 끝난 상태 — 열린 요청 수·재분석 대상에서 뺀다 */
    public static final List<String> CLOSED_STATUSES = List.of(CLOSED, CANCELLED, DISMISSED);

    private ProgressStatuses() {
    }
}
