package com.weave.billing.facade;

import com.weave.billing.dto.AgreementBillingSummary;
import com.weave.billing.dto.ExecutionStatusView;
import com.weave.billing.integration.BillingExternalGateway;
import com.weave.billing.repository.BillingCandidateRepository;
import com.weave.billing.repository.ExecutionRepository;
import com.weave.billing.repository.InvoiceItemRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * F파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 billing의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.billing.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BillingFacade {

    private final ExecutionRepository executionRepository;
    private final BillingCandidateRepository candidateRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final BillingExternalGateway externalGateway;

    /** 다른 파트: 합의 항목에 실행이 등록된 경우 현재 상태를 반환한다. */
    public Optional<ExecutionStatusView> findExecutionStatus(UUID agreementItemId) {
        return executionRepository.findByAgreementItemId(agreementItemId)
                .map(execution -> new ExecutionStatusView(execution.getExecutionId(),
                        execution.getAgreementItemId(), execution.getExecutionStatus(),
                        execution.getAuthorizedAt(), execution.getCompletedDate()));
    }

    /** 다른 파트: 합의액 대비 실제 발행액과 잔액을 조회한다. 청구서 초안은 발행액에서 제외한다. */
    public AgreementBillingSummary getAgreementBillingSummary(UUID agreementItemId) {
        var agreementItem = externalGateway.getAgreementItem(agreementItemId);
        var candidate = candidateRepository.findByAgreementItemId(agreementItemId);
        BigDecimal issued = candidate
                .map(value -> invoiceItemRepository.sumIssuedByCandidateId(value.getBillingCandidateId()))
                .orElse(BigDecimal.ZERO.setScale(2));
        if (issued.compareTo(agreementItem.agreedAmount()) > 0) {
            throw new BusinessException(GlobalErrorCode.CONFLICT,
                    "실제 발행액이 최종 합의액을 초과한 데이터가 존재합니다.");
        }
        return new AgreementBillingSummary(agreementItemId,
                candidate.map(value -> value.getBillingCandidateId()).orElse(null),
                candidate.map(value -> value.getEligibilityStatus()).orElse(null),
                agreementItem.agreedAmount(), issued, agreementItem.agreedAmount().subtract(issued));
    }
}
