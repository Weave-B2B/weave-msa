package com.weave.agreement.dto;

import com.weave.agreement.domain.ChargeType;
import com.weave.agreement.domain.CommercialDecision;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** AgreementFacade가 F 등 다른 파트에 제공하는 확정 합의 항목. */
public record AgreementItemView(
        UUID agreementItemId,
        UUID changeAgreementId,
        UUID requestItemId,
        UUID projectId,
        BigDecimal agreedAmount,
        String currency,
        ChargeType chargeType,
        CommercialDecision commercialDecision,
        boolean completionRequired,
        boolean acceptanceRequired,
        OffsetDateTime finalizedAt
) {
}
