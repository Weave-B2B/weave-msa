package com.weave.project.entity.enums;

/** 문서 검토 실행 상태 (#127). QUEUED → COMPLETED / FAILED */
public enum DocumentReviewStatus {
    QUEUED, COMPLETED, FAILED;

    public boolean isRunning() {
        return this == QUEUED;
    }
}
