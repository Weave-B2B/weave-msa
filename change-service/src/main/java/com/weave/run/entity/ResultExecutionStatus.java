package com.weave.run.entity;

/** 결과 커밋의 실행 결과. SKIPPED는 Agent 상태에만 있고 정책 확정 전이라 커밋으로 만들 수 없다. */
public enum ResultExecutionStatus {
    COMPLETED, FAILED
}
