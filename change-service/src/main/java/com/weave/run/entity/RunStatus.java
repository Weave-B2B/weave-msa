package com.weave.run.entity;

import java.util.Set;

/** Run 전체 상태. Agent별 실행 상태(AgentStatus)와 구분한다. */
public enum RunStatus {
    QUEUED, RUNNING, WAITING_INPUT, WAITING_PM_REVIEW, COMPLETED, FAILED;

    public boolean canMoveTo(RunStatus target) {
        return allowedNext().contains(target);
    }

    public boolean isWaitingForUser() {
        return this == WAITING_INPUT || this == WAITING_PM_REVIEW;
    }

    private Set<RunStatus> allowedNext() {
        return switch (this) {
            case QUEUED -> Set.of(RUNNING, FAILED);
            case RUNNING -> Set.of(RUNNING, WAITING_INPUT, WAITING_PM_REVIEW, COMPLETED, FAILED);
            case WAITING_INPUT, WAITING_PM_REVIEW -> Set.of(RUNNING, FAILED);
            case COMPLETED, FAILED -> Set.of(RUNNING);
        };
    }
}
