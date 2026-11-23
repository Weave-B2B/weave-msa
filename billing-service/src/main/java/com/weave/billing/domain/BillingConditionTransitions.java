package com.weave.billing.domain;

import java.util.Map;
import java.util.Set;

/** 청구 조건은 충족·면제 후 되돌릴 수 없고, 실패 조건만 재확인할 수 있다. */
public final class BillingConditionTransitions {
    private static final Map<BillingConditionStatus, Set<BillingConditionStatus>> ALLOWED = Map.of(
            BillingConditionStatus.PENDING, Set.of(BillingConditionStatus.SATISFIED,
                    BillingConditionStatus.WAIVED, BillingConditionStatus.FAILED),
            BillingConditionStatus.FAILED, Set.of(BillingConditionStatus.SATISFIED,
                    BillingConditionStatus.WAIVED),
            BillingConditionStatus.SATISFIED, Set.of(),
            BillingConditionStatus.WAIVED, Set.of());

    private BillingConditionTransitions() {
    }

    public static boolean allows(BillingConditionStatus from, BillingConditionStatus to) {
        return from == to || ALLOWED.get(from).contains(to);
    }
}
