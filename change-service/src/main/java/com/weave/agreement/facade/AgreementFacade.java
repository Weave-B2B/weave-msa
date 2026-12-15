package com.weave.agreement.facade;

import com.weave.agreement.dto.AgreementDtos.ProposalCreateRequest;
import com.weave.agreement.dto.AgreementDtos.ProposalResponse;
import com.weave.agreement.dto.AgreementItemView;
import com.weave.agreement.dto.AgreementView;
import com.weave.agreement.entity.AgreementItem;
import com.weave.agreement.entity.ChangeAgreement;
import com.weave.agreement.repository.AgreementItemRepository;
import com.weave.agreement.repository.ChangeAgreementRepository;
import com.weave.agreement.service.AgreementService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * E파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 agreement의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.agreement.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AgreementFacade {

    private final ChangeAgreementRepository agreementRepository;
    private final AgreementItemRepository agreementItemRepository;
    private final ObjectProvider<AgreementService> agreementServiceProvider;

    /** 오케스트레이션(Run) 등: PM 승인된 내용으로 협의안 버전을 생성한다. */
    @Transactional
    public ProposalResponse createProposalVersion(ProposalCreateRequest request, UUID actorId) {
        return agreementServiceProvider.getObject().createVersion(request, actorId);
    }

    /** 특정 협의안 버전 상세 조회 (접근 권한 검증 포함) */
    public ProposalResponse getProposal(UUID proposalId, UUID actorId) {
        return agreementServiceProvider.getObject().getProposal(proposalId, actorId);
    }

    @Transactional
    public ProposalResponse getProposalForApproval(UUID id, UUID actorId) {
        return agreementServiceProvider.getObject().getForApproval(id, actorId);
    }

    /** 메일 발송 성공 후 견적 전달 이력 기록 및 버전 동결 */
    @Transactional
    public com.weave.agreement.dto.AgreementDtos.DeliveryResponse recordDelivery(
            UUID proposalId,
            com.weave.agreement.dto.AgreementDtos.DeliveryCreateRequest request,
            UUID actorId) {
        return agreementServiceProvider.getObject().recordDelivery(proposalId, request, actorId);
    }

    /** F: 실행·청구 판단에 필요한 확정 합의 항목을 조회한다. */
    /** 기준선 삭제 판단용(프로젝트 서비스): 이 기준선들 중 변경 합의의 근거로 쓰인 것 */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<UUID> baselineIdsUsedByAgreements(Collection<UUID> baselineIds) {
        return agreementRepository.findUsedBaselineIds(baselineIds);
    }

    public AgreementItemView getAgreementItem(UUID agreementItemId) {
        AgreementItem item = agreementItemRepository.findById(agreementItemId)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND, "최종 합의 항목을 찾을 수 없습니다."));
        return toItemView(item);
    }

    /** A 등: 최종 합의와 항목 전체를 조회한다. */
    public AgreementView getAgreement(UUID changeAgreementId) {
        ChangeAgreement agreement = requireAgreement(changeAgreementId);
        var items = agreementItemRepository.findByChangeAgreementChangeAgreementId(changeAgreementId)
                .stream().map(this::toItemView).toList();
        return new AgreementView(agreement.getChangeAgreementId(), agreement.getProjectId(),
                agreement.getBaselineId(), agreement.getDocumentVersionId(),
                agreement.getAgreementCommercialDecision(), agreement.getAgreedAmount(),
                agreement.getAgreementCurrency(), agreement.getCompletionRequired(),
                agreement.getAcceptanceRequired(), agreement.getFinalizedAt(), items);
    }

    public record FinalizedBudgetItem(UUID agreementId,UUID requestItemId,BigDecimal amount,String currency,String decision) {}
    public java.util.List<FinalizedBudgetItem> finalizedBudgetItems(UUID projectId) {
        return agreementRepository.findByProjectIdOrderByFinalizedAtAsc(projectId).stream().flatMap(a ->
            agreementItemRepository.findByChangeAgreementChangeAgreementId(a.getChangeAgreementId()).stream().map(i ->
                new FinalizedBudgetItem(a.getChangeAgreementId(),i.getRequestItemId(),i.getAgreedAmount(),a.getAgreementCurrency(),a.getAgreementCommercialDecision().name()))).toList();
    }

    public record FinalizedAgreementAmount(UUID agreementId, BigDecimal amount,
                                           String currency, OffsetDateTime finalizedAt) {}

    public List<FinalizedAgreementAmount> listFinalizedAmounts(UUID projectId) {
        return agreementRepository.findByProjectIdOrderByFinalizedAtAsc(projectId).stream()
                .map(agreement -> new FinalizedAgreementAmount(agreement.getChangeAgreementId(),
                        agreement.getAgreedAmount(), agreement.getAgreementCurrency(), agreement.getFinalizedAt()))
                .toList();
    }

    public boolean hasFinalizedItems(Collection<UUID> stableItemKeys) {
        return !stableItemKeys.isEmpty() && agreementItemRepository.existsByStableItemKeyIn(stableItemKeys);
    }

    /**
     * C: AI의 approved_change_ref가 같은 프로젝트의 확정 합의이고,
     * 동일 stableItemKey에 대한 합의인지 검증한다.
     */
    public void validateApprovedChangeReference(
            UUID changeAgreementId, UUID projectId, UUID stableItemKey) {
        ChangeAgreement agreement = requireAgreement(changeAgreementId);
        if (!agreement.getProjectId().equals(projectId)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "변경 합의가 분석 대상 프로젝트에 속하지 않습니다.");
        }
        boolean matched = agreementItemRepository
                .findByChangeAgreementChangeAgreementId(changeAgreementId).stream()
                .anyMatch(item -> item.getStableItemKey().equals(stableItemKey));
        if (!matched) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "변경 합의가 분석 대상 항목과 연결되지 않습니다.");
        }
    }

    /** C의 AI 결과가 문자열 참조를 제공하는 경우 UUID 형식까지 E가 함께 검증한다. */
    public void validateApprovedChangeReference(
            String approvedChangeRef, UUID projectId, UUID stableItemKey) {
        try {
            validateApprovedChangeReference(UUID.fromString(approvedChangeRef), projectId, stableItemKey);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "approved_change_ref 형식이 올바르지 않습니다.");
        }
    }

    private ChangeAgreement requireAgreement(UUID id) {
        return agreementRepository.findById(id)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND, "최종 합의를 찾을 수 없습니다."));
    }

    private AgreementItemView toItemView(AgreementItem item) {
        ChangeAgreement agreement = item.getChangeAgreement();
        return new AgreementItemView(item.getAgreementItemId(), agreement.getChangeAgreementId(),
                item.getRequestItemId(), agreement.getProjectId(), item.getAgreedAmount(),
                agreement.getAgreementCurrency(), item.getChargeType(),
                agreement.getAgreementCommercialDecision(), agreement.getCompletionRequired(),
                agreement.getAcceptanceRequired(), agreement.getFinalizedAt());
    }
}
