package com.weave.billing.dto;

import com.weave.billing.domain.BillingEligibilityStatus;
import java.math.BigDecimal;
import java.util.UUID;

/** BillingFacade가 제공하는 최종 합의 항목별 발행 금액 요약. 초안 금액은 포함하지 않는다. */
public record AgreementBillingSummary(
        UUID agreementItemId,
        UUID billingCandidateId,
        BillingEligibilityStatus eligibilityStatus,
        BigDecimal agreedAmount,
        BigDecimal issuedAmount,
        BigDecimal remainingAmount
) {
}
