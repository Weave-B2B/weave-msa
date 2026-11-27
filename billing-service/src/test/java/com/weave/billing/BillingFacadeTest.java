package com.weave.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.billing.domain.BillingEligibilityStatus;
import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.billing.entity.BillingCandidate;
import com.weave.billing.facade.BillingFacade;
import com.weave.billing.integration.BillingExternalGateway;
import com.weave.billing.repository.BillingCandidateRepository;
import com.weave.billing.repository.ExecutionRepository;
import com.weave.billing.repository.InvoiceItemRepository;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BillingFacadeTest {

    @Test
    void 합의액에서_실제_발행액만_차감한다() {
        var executions = mock(ExecutionRepository.class);
        var candidates = mock(BillingCandidateRepository.class);
        var invoiceItems = mock(InvoiceItemRepository.class);
        var gateway = mock(BillingExternalGateway.class);
        var facade = new BillingFacade(executions, candidates, invoiceItems, gateway);
        UUID itemId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        BillingCandidate candidate = mock(BillingCandidate.class);
        when(gateway.getAgreementItem(itemId)).thenReturn(new AgreementItemSnapshot(
                itemId, UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("100.00"), "KRW", "PAID", true, true, true, true));
        when(candidates.findByAgreementItemId(itemId)).thenReturn(Optional.of(candidate));
        when(candidate.getBillingCandidateId()).thenReturn(candidateId);
        when(candidate.getEligibilityStatus()).thenReturn(BillingEligibilityStatus.ELIGIBLE);
        when(invoiceItems.sumIssuedByCandidateId(candidateId)).thenReturn(new BigDecimal("40.00"));

        var result = facade.getAgreementBillingSummary(itemId);

        assertEquals(new BigDecimal("40.00"), result.issuedAmount());
        assertEquals(new BigDecimal("60.00"), result.remainingAmount());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("프로젝트 미청구는 청구가능 후보의 잔액만 통화별로 합산한다")
    void sumsOnlyEligibleCandidateBalancesByCurrency() {
        TestFixture fixture = new TestFixture();
        UUID projectId = UUID.randomUUID();
        UUID fullId = UUID.randomUUID();
        UUID exhaustedId = UUID.randomUUID();
        BillingCandidate full = fixture.candidate(projectId, fullId, UUID.randomUUID(), new BigDecimal("100.00"));
        BillingCandidate exhausted = fixture.candidate(projectId, exhaustedId, UUID.randomUUID(), new BigDecimal("50.00"));
        when(fixture.candidates.findByProjectIdInAndEligibilityStatus(List.of(projectId), BillingEligibilityStatus.ELIGIBLE))
                .thenReturn(List.of(full, exhausted));
        UUID fullItemId = full.getAgreementItemId();
        UUID exhaustedItemId = exhausted.getAgreementItemId();
        when(fixture.gateway.getAgreementItem(fullItemId)).thenReturn(fixture.item(fullItemId, projectId, "100000.00", "KRW"));
        when(fixture.gateway.getAgreementItem(exhaustedItemId)).thenReturn(fixture.item(exhaustedItemId, projectId, "200000.00", "KRW"));
        when(fixture.invoiceItems.sumIssuedByCandidateId(fullId)).thenReturn(new BigDecimal("40000.00"));
        when(fixture.invoiceItems.sumIssuedByCandidateId(exhaustedId)).thenReturn(new BigDecimal("100000.00"));

        var result = fixture.facade.getProjectUnbilledSummary(projectId);

        assertEquals(1, result.size());
        assertEquals("KRW", result.get(0).currency());
        assertEquals(new BigDecimal("60000.00"), result.get(0).amount());
        assertEquals(1L, result.get(0).billableCount());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("프로젝트 미청구는 통화가 다르면 나누고 후보가 없으면 비어있다")
    void separatesCurrenciesAndReturnsEmptyForNoCandidates() {
        TestFixture fixture = new TestFixture();
        UUID projectId = UUID.randomUUID();
        UUID emptyProjectId = UUID.randomUUID();
        BillingCandidate krw = fixture.candidate(projectId, UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("100.00"));
        BillingCandidate usd = fixture.candidate(projectId, UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("100.00"));
        when(fixture.candidates.findByProjectIdInAndEligibilityStatus(List.of(projectId), BillingEligibilityStatus.ELIGIBLE))
                .thenReturn(List.of(usd, krw));
        UUID krwItemId = krw.getAgreementItemId();
        UUID usdItemId = usd.getAgreementItemId();
        when(fixture.gateway.getAgreementItem(krwItemId)).thenReturn(fixture.item(krwItemId, projectId, "10000.00", "KRW"));
        when(fixture.gateway.getAgreementItem(usdItemId)).thenReturn(fixture.item(usdItemId, projectId, "300.00", "USD"));
        when(fixture.invoiceItems.sumIssuedByCandidateId(krw.getBillingCandidateId())).thenReturn(BigDecimal.ZERO);
        when(fixture.invoiceItems.sumIssuedByCandidateId(usd.getBillingCandidateId())).thenReturn(BigDecimal.ZERO);

        var result = fixture.facade.getProjectUnbilledSummary(projectId);

        assertEquals(List.of("KRW", "USD"), result.stream().map(value -> value.currency()).toList());
        assertEquals(new BigDecimal("10000.00"), result.get(0).amount());
        assertEquals(new BigDecimal("300.00"), result.get(1).amount());
        assertEquals(List.of(), fixture.facade.getProjectUnbilledSummary(emptyProjectId));
        assertEquals(Map.of(), fixture.facade.getProjectUnbilledSummaries(List.of()));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("여러 프로젝트 미청구는 후보 조회 한번으로 프로젝트별로 나눈다")
    void groupsMultipleProjectsWithSingleCandidateQuery() {
        TestFixture fixture = new TestFixture();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID empty = UUID.randomUUID();
        BillingCandidate firstCandidate = fixture.candidate(first, UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("100.00"));
        BillingCandidate secondCandidate = fixture.candidate(second, UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("100.00"));
        when(fixture.candidates.findByProjectIdInAndEligibilityStatus(List.of(first, second, empty), BillingEligibilityStatus.ELIGIBLE))
                .thenReturn(List.of(firstCandidate, secondCandidate));
        UUID firstItemId = firstCandidate.getAgreementItemId();
        UUID secondItemId = secondCandidate.getAgreementItemId();
        when(fixture.gateway.getAgreementItem(firstItemId)).thenReturn(fixture.item(firstItemId, first, "1000.00", "KRW"));
        when(fixture.gateway.getAgreementItem(secondItemId)).thenReturn(fixture.item(secondItemId, second, "50.00", "USD"));
        when(fixture.invoiceItems.sumIssuedByCandidateId(firstCandidate.getBillingCandidateId())).thenReturn(new BigDecimal("250.00"));
        when(fixture.invoiceItems.sumIssuedByCandidateId(secondCandidate.getBillingCandidateId())).thenReturn(BigDecimal.ZERO);

        var result = fixture.facade.getProjectUnbilledSummaries(List.of(first, second, empty));

        assertEquals(new BigDecimal("750.00"), result.get(first).get(0).amount());
        assertEquals(new BigDecimal("50.00"), result.get(second).get(0).amount());
        assertEquals(List.of(), result.get(empty));
        verify(fixture.candidates, times(1)).findByProjectIdInAndEligibilityStatus(anyList(), eq(BillingEligibilityStatus.ELIGIBLE));
    }

    private static class TestFixture {
        final BillingCandidateRepository candidates = mock(BillingCandidateRepository.class);
        final InvoiceItemRepository invoiceItems = mock(InvoiceItemRepository.class);
        final BillingExternalGateway gateway = mock(BillingExternalGateway.class);
        final BillingFacade facade = new BillingFacade(mock(ExecutionRepository.class), candidates, invoiceItems, gateway);

        BillingCandidate candidate(UUID projectId, UUID candidateId, UUID itemId, BigDecimal ratio) {
            BillingCandidate candidate = mock(BillingCandidate.class);
            when(candidate.getProjectId()).thenReturn(projectId);
            when(candidate.getBillingCandidateId()).thenReturn(candidateId);
            when(candidate.getAgreementItemId()).thenReturn(itemId);
            when(candidate.getBillingRatio()).thenReturn(ratio);
            return candidate;
        }

        AgreementItemSnapshot item(UUID itemId, UUID projectId, String amount, String currency) {
            return new AgreementItemSnapshot(itemId, UUID.randomUUID(), projectId, new BigDecimal(amount), currency,
                    "PAID", true, true, true, true);
        }
    }
}
