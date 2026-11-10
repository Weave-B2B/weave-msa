package com.weave.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.agreement.domain.ChargeType;
import com.weave.agreement.domain.CommercialDecision;
import com.weave.agreement.dto.AgreementItemView;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.billing.domain.BillingEligibilityStatus;
import com.weave.billing.entity.BillingCandidate;
import com.weave.billing.facade.BillingFacade;
import com.weave.billing.repository.BillingCandidateRepository;
import com.weave.billing.repository.ExecutionRepository;
import com.weave.billing.repository.InvoiceItemRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BillingFacadeTest {

    @Test
    void 합의액에서_실제_발행액만_차감한다() {
        var executions = mock(ExecutionRepository.class);
        var candidates = mock(BillingCandidateRepository.class);
        var invoiceItems = mock(InvoiceItemRepository.class);
        var agreements = mock(AgreementFacade.class);
        var facade = new BillingFacade(executions, candidates, invoiceItems, agreements);
        UUID itemId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        BillingCandidate candidate = mock(BillingCandidate.class);
        when(agreements.getAgreementItem(itemId)).thenReturn(new AgreementItemView(
                itemId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("100.00"), "KRW", ChargeType.PAID,
                CommercialDecision.PAID, true, true, OffsetDateTime.now()));
        when(candidates.findByAgreementItemId(itemId)).thenReturn(Optional.of(candidate));
        when(candidate.getBillingCandidateId()).thenReturn(candidateId);
        when(candidate.getEligibilityStatus()).thenReturn(BillingEligibilityStatus.ELIGIBLE);
        when(invoiceItems.sumIssuedByCandidateId(candidateId)).thenReturn(new BigDecimal("40.00"));

        var result = facade.getAgreementBillingSummary(itemId);

        assertEquals(new BigDecimal("40.00"), result.issuedAmount());
        assertEquals(new BigDecimal("60.00"), result.remainingAmount());
    }
}
