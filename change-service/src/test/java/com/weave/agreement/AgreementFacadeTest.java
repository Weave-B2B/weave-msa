package com.weave.agreement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.agreement.domain.ChargeType;
import com.weave.agreement.domain.CommercialDecision;
import com.weave.agreement.entity.AgreementItem;
import com.weave.agreement.entity.ChangeAgreement;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.agreement.repository.AgreementItemRepository;
import com.weave.agreement.repository.ChangeAgreementRepository;
import com.weave.agreement.service.AgreementService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class AgreementFacadeTest {

    private final ChangeAgreementRepository agreements = mock(ChangeAgreementRepository.class);
    private final AgreementItemRepository items = mock(AgreementItemRepository.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<AgreementService> agreementServiceProvider = mock(ObjectProvider.class);
    private final AgreementFacade facade = new AgreementFacade(agreements, items, agreementServiceProvider);

    @Test
    void F에_확정_합의_항목을_엔티티가_아닌_뷰로_제공한다() {
        UUID itemId = UUID.randomUUID();
        UUID agreementId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ChangeAgreement agreement = mock(ChangeAgreement.class);
        AgreementItem item = mock(AgreementItem.class);
        when(items.findById(itemId)).thenReturn(Optional.of(item));
        when(item.getAgreementItemId()).thenReturn(itemId);
        when(item.getChangeAgreement()).thenReturn(agreement);
        when(item.getAgreedAmount()).thenReturn(new BigDecimal("100.00"));
        when(item.getChargeType()).thenReturn(ChargeType.PAID);
        when(agreement.getChangeAgreementId()).thenReturn(agreementId);
        when(agreement.getProjectId()).thenReturn(projectId);
        when(agreement.getAgreementCurrency()).thenReturn("KRW");
        when(agreement.getAgreementCommercialDecision()).thenReturn(CommercialDecision.PAID);
        when(agreement.getCompletionRequired()).thenReturn(true);
        when(agreement.getAcceptanceRequired()).thenReturn(true);
        when(agreement.getFinalizedAt()).thenReturn(OffsetDateTime.parse("2026-11-02T00:00:00Z"));

        var result = facade.getAgreementItem(itemId);

        assertEquals(itemId, result.agreementItemId());
        assertEquals(projectId, result.projectId());
        assertEquals(new BigDecimal("100.00"), result.agreedAmount());
    }

    @Test
    void 다른_프로젝트의_approvedChangeRef는_거부한다() {
        UUID agreementId = UUID.randomUUID();
        ChangeAgreement agreement = mock(ChangeAgreement.class);
        when(agreements.findById(agreementId)).thenReturn(Optional.of(agreement));
        when(agreement.getProjectId()).thenReturn(UUID.randomUUID());

        var exception = assertThrows(BusinessException.class, () ->
                facade.validateApprovedChangeReference(
                        agreementId, UUID.randomUUID(), UUID.randomUUID()));

        assertEquals(GlobalErrorCode.INVALID_INPUT, exception.getErrorCode());
    }

    @Test
    void 같은_프로젝트와_논리항목의_approvedChangeRef를_검증한다() {
        UUID agreementId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID stableItemKey = UUID.randomUUID();
        ChangeAgreement agreement = mock(ChangeAgreement.class);
        AgreementItem item = mock(AgreementItem.class);
        when(agreements.findById(agreementId)).thenReturn(Optional.of(agreement));
        when(agreement.getProjectId()).thenReturn(projectId);
        when(items.findByChangeAgreementChangeAgreementId(agreementId)).thenReturn(List.of(item));
        when(item.getStableItemKey()).thenReturn(stableItemKey);

        facade.validateApprovedChangeReference(agreementId, projectId, stableItemKey);
    }
}
