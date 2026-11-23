package com.weave.billing.domain;

import java.util.Map;
import java.util.Set;

public final class ExecutionTransitions {
    private static final Map<ExecutionStatus, Set<ExecutionStatus>> ALLOWED = Map.of(
            ExecutionStatus.NOT_STARTED, Set.of(ExecutionStatus.IN_PROGRESS, ExecutionStatus.CANCELLED),
            ExecutionStatus.IN_PROGRESS, Set.of(ExecutionStatus.ON_HOLD, ExecutionStatus.COMPLETED, ExecutionStatus.CANCELLED),
            ExecutionStatus.ON_HOLD, Set.of(ExecutionStatus.IN_PROGRESS, ExecutionStatus.CANCELLED),
            ExecutionStatus.COMPLETED, Set.of(),
            ExecutionStatus.CANCELLED, Set.of());
    private ExecutionTransitions() {}
    public static boolean allows(ExecutionStatus from, ExecutionStatus to) {
        return from == to || ALLOWED.get(from).contains(to);
    }
}
