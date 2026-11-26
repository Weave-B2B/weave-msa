package com.weave.agreement.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record InternalAgreementItemResponse(UUID agreementItemId, UUID changeAgreementId, UUID projectId,
        BigDecimal agreedAmount, String currency, String chargeType,
        boolean completionRequired, boolean acceptanceRequired) {}
