package com.weave.billing.facade;

import com.weave.billing.dto.AgreementBillingSummary;
import com.weave.billing.dto.ExecutionStatusView;
import com.weave.billing.dto.ProjectUnbilledSummary;
import com.weave.billing.domain.BillingEligibilityStatus;
import com.weave.billing.integration.BillingExternalGateway;
import com.weave.billing.repository.BillingCandidateRepository;
import com.weave.billing.repository.ExecutionRepository;
import com.weave.billing.repository.InvoiceItemRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.math.RoundingMode;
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
    private static final BigDecimal PERCENT = new BigDecimal("100");
    private static final int AMOUNT_SCALE = 2;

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

    /** 프로젝트의 청구 가능 후보 중 실제 발행액을 뺀 양수 잔액을 통화별로 반환한다. */
    public List<ProjectUnbilledSummary> getProjectUnbilledSummary(UUID projectId) {
        if (projectId == null) return List.of();
        return getProjectUnbilledSummaries(List.of(projectId)).getOrDefault(projectId, List.of());
    }

    /** 후보를 한 번 조회한 뒤 프로젝트별·통화별로 미청구 잔액을 집계한다. */
    public Map<UUID, List<ProjectUnbilledSummary>> getProjectUnbilledSummaries(List<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) return Map.of();
        var candidates = candidateRepository.findByProjectIdInAndEligibilityStatus(projectIds, BillingEligibilityStatus.ELIGIBLE);
        Map<UUID, Map<String, ProjectUnbilledSummary>> grouped = new LinkedHashMap<>();
        for (var candidate : candidates) {
            var item = externalGateway.getAgreementItem(candidate.getAgreementItemId());
            var remaining = limit(item.agreedAmount(), candidate.getBillingRatio())
                    .subtract(invoiceItemRepository.sumIssuedByCandidateId(candidate.getBillingCandidateId()));
            if (remaining.signum() <= 0) continue;
            var amount = remaining.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
            grouped.computeIfAbsent(candidate.getProjectId(), k -> new LinkedHashMap<>())
                    .merge(item.currency(), new ProjectUnbilledSummary(item.currency(), amount, 1L),
                            (a, b) -> new ProjectUnbilledSummary(a.currency(), a.amount().add(b.amount()), a.billableCount() + b.billableCount()));
        }
        Map<UUID, List<ProjectUnbilledSummary>> result = new LinkedHashMap<>();
        for (var id : projectIds) {
            var values = new ArrayList<>(grouped.getOrDefault(id, Map.of()).values());
            values.sort(Comparator.comparing(ProjectUnbilledSummary::currency));
            result.put(id, List.copyOf(values));
        }
        return result;
    }

    private BigDecimal limit(BigDecimal agreedAmount, BigDecimal billingRatio) {
        return agreedAmount.multiply(billingRatio).divide(PERCENT, AMOUNT_SCALE, RoundingMode.HALF_UP);
    }
}
