package com.weave.billing.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record AgreementItemSnapshot(
        UUID agreementItemId,
        UUID agreementId,
        UUID projectId,
        BigDecimal agreedAmount,
        String currency,
        String chargeType,
        boolean completionRequired,
        boolean acceptanceRequired,
        boolean customerApproved,
        boolean internallyApproved) {
}
