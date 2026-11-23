package com.weave.billing.dto;

import com.weave.billing.domain.ExecutionStatus;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** BillingFacade가 제공하는 합의 항목별 실행 상태. */
public record ExecutionStatusView(
        UUID executionId,
        UUID agreementItemId,
        ExecutionStatus status,
        OffsetDateTime authorizedAt,
        LocalDate completedDate
) {
}
