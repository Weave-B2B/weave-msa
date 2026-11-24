package com.weave.agreement.dto;

import com.weave.agreement.domain.CommercialDecision;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** AgreementFacade가 제공하는 최종 합의와 그 항목의 읽기 전용 뷰. */
public record AgreementView(
        UUID changeAgreementId,
        UUID projectId,
        UUID baselineId,
        UUID documentVersionId,
        CommercialDecision commercialDecision,
        BigDecimal agreedAmount,
        String currency,
        boolean completionRequired,
        boolean acceptanceRequired,
        OffsetDateTime finalizedAt,
        List<AgreementItemView> items
) {
}
