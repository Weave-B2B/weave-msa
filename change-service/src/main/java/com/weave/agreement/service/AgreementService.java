package com.weave.agreement.service;

import static com.weave.agreement.dto.AgreementDtos.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.client.AiProposalDraftClient;
import com.weave.agreement.client.AiProposalDraftClient.ProposalDraftAiRequest;
import com.weave.agreement.client.AiProposalDraftClient.ProposalDraftAiResponse;
import com.weave.agreement.domain.*;
import com.weave.agreement.entity.*;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.agreement.repository.*;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.change.integration.ChangeIdentityGateway.AuditRecord;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.change.integration.ChangeProjectGateway.AgreementBaselineCommand;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.facade.ScopeFacade;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DataIntegrityViolationException;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AgreementService {
    private final ProposalVersionRepository proposalRepository;
    private final DeliveryRecordRepository deliveryRepository;
    private final CustomerResponseRepository responseRepository;
    private final ResponseEvidenceRepository evidenceRepository;
    private final ChangeAgreementRepository agreementRepository;
    private final AgreementItemRepository agreementItemRepository;
    private final ChangeRequestFacade changeRequestFacade;
    private final EstimateFacade estimateFacade;
    private final ChangeProjectGateway projectFacade;
    private final ChangeIdentityGateway commonFacade;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final ScopeFacade scopeFacade;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AiProposalDraftClient aiProposalDraftClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public AiDraftResponse requestAiDraft(AiDraftRequest request, UUID actorId) {
        var review = changeRequestFacade.getReviewContext(request.reviewVersionId());
        commonFacade.assertProjectAccess(actorId, review.projectId());
        commonFacade.assertProjectNotReadOnly(actorId, review.projectId());
        validateProposalSource(review.reviewVersionId(), review.frozen(), review.latestFrozenVersion());
        var job = aiAnalysisFacade.requestProposalDraft(request.reviewVersionId(), actorId, request.inputHash());

        if (aiProposalDraftClient != null) {
            try {
                var reviewItems = changeRequestFacade.getReviewItems(request.reviewVersionId());
                List<String> itemTitles = reviewItems.items() == null ? List.of()
                        : reviewItems.items().stream().map(ReviewItemsResponse.Item::content).toList();
                var summary = estimateFacade.getEstimateSummary(request.reviewVersionId(), actorId);
                List<String> tasks = summary.lines() == null ? List.of()
                        : summary.lines().stream().map(EstimateLineResponse::task).toList();
                long totalPrice = summary.totalPrice() == null ? 0L : summary.totalPrice().longValue();

                ProposalDraftAiResponse aiResp = aiProposalDraftClient.generateDraft(new ProposalDraftAiRequest(
                        review.changeRequestId().toString(),
                        review.projectId().toString(),
                        request.reviewVersionId().toString(),
                        itemTitles,
                        tasks,
                        totalPrice,
                        summary.currency() == null ? "KRW" : summary.currency(),
                        "mock-llm-v1"
                ));

                if (aiResp != null) {
                    ObjectNode resultNode = objectMapper.createObjectNode();
                    resultNode.put("subject", aiResp.subject());
                    resultNode.put("body", aiResp.body());
                    resultNode.put("model", aiResp.model());
                    aiAnalysisFacade.complete(job.aiAnalysisId(), resultNode);
                }
            } catch (Exception e) {
                aiAnalysisFacade.fail(job.aiAnalysisId(), "AI_DRAFT_CALL_FAILED", true);
            }
        }

        recordAudit(review.projectId(), "AI_ANALYSIS", job.aiAnalysisId(), "PROPOSAL_AI_REQUESTED",
                actorId, Map.of(), Map.of("reviewVersionId", request.reviewVersionId(),
                        "status", job.status()), null, now());
        return new AiDraftResponse(job.aiAnalysisId(), job.status());
    }

    @Transactional
    public ProposalResponse createVersion(ProposalCreateRequest request, UUID actorId) {
        var review = changeRequestFacade.getReviewContext(request.reviewVersionId());
        commonFacade.assertProjectAccess(actorId, review.projectId());
        commonFacade.assertProjectNotReadOnly(actorId, review.projectId());
        validateProposalSource(review.reviewVersionId(), review.frozen(), review.latestFrozenVersion());
        var latest = proposalRepository.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(request.reviewVersionId());
        if (latest.isPresent() && latest.get().getFrozenAt() == null) {
            var prior = proposalRepository.findWithLockByProposalVersionId(latest.get().getProposalVersionId())
                    .orElseThrow(() -> new BusinessException(AgreementErrorCode.PROPOSAL_NOT_FOUND));
            boolean approved = estimateFacade.hasApprovedContent(prior.getProposalVersionId(), prior.getProposalContentHash());
            if (!approved) throw new BusinessException(AgreementErrorCode.PROPOSAL_DRAFT_EXISTS);
            var current = proposalRepository.findFirstByReviewVersionIdOrderByProposalVersionNoDesc(request.reviewVersionId());
            if (current.isEmpty() || !current.get().getProposalVersionId().equals(prior.getProposalVersionId()))
                throw new BusinessException(AgreementErrorCode.PROPOSAL_DRAFT_EXISTS);
        }
        int version = latest.map(p -> p.getProposalVersionNo() + 1).orElse(1);
        ProposalVersion saved = proposalRepository.save(ProposalVersion.create(request.reviewVersionId(), version,
                request.proposalText(), money(request.proposedAmount()), request.currency(),
                hash(request.proposalText(), request.proposedAmount(), request.currency(), request.calculationSnapshotHash(), request.registrationDetails()), actorId, now(), request.calculationSnapshotHash()));
        saved.registerDetails(request.registrationDetails());
        recordAudit(review.projectId(), "PROPOSAL_VERSION", saved.getProposalVersionId(), "CREATED",
                actorId, Map.of(), proposalAuditValues(saved), null, saved.getCreatedAt());
        return toProposal(saved);
    }

    /** Locks the E draft so a concurrent edit/delivery cannot race D reapproval. */
    @Transactional
    public ProposalResponse getForApproval(UUID proposalId, UUID actorId) {
        ProposalVersion proposal = proposalRepository.findWithLockByProposalVersionId(proposalId)
                .orElseThrow(() -> new BusinessException(AgreementErrorCode.PROPOSAL_NOT_FOUND));
        assertProposalAccess(proposal, actorId);
        if (proposal.getFrozenAt() != null) throw new BusinessException(AgreementErrorCode.PROPOSAL_ALREADY_DELIVERED);
        var review = changeRequestFacade.getReviewContext(proposal.getReviewVersionId());
        validateProposalSource(review.reviewVersionId(), review.frozen(), review.latestFrozenVersion());
        return toProposal(proposal);
    }

    public List<ProposalResponse> listVersions(UUID reviewVersionId, UUID actorId) {
        var review = changeRequestFacade.getReviewContext(reviewVersionId);
        commonFacade.assertProjectAccess(actorId, review.projectId());
        return proposalRepository.findByReviewVersionIdOrderByProposalVersionNoDesc(reviewVersionId)
                .stream().map(this::toProposal).toList();
    }

    public ProposalResponse getProposal(UUID proposalId, UUID actorId) {
        ProposalVersion proposal = requireProposal(proposalId);
        assertProposalAccess(proposal, actorId);
        return toProposal(proposal);
    }

    @Transactional
    public ProposalResponse updateDraft(UUID proposalId, ProposalUpdateRequest request, UUID actorId) {
        ProposalVersion proposal = proposalRepository.findWithLockByProposalVersionId(proposalId)
                .orElseThrow(() -> new BusinessException(AgreementErrorCode.PROPOSAL_NOT_FOUND));
        UUID projectId = assertProposalAccess(proposal, actorId);
        commonFacade.assertProjectNotReadOnly(actorId, projectId);
        if (proposal.getFrozenAt() != null)
            throw new BusinessException(AgreementErrorCode.PROPOSAL_ALREADY_DELIVERED);
        if (request.expectedContentHash()!=null && !request.expectedContentHash().equals(proposal.getProposalContentHash()))
            throw new BusinessException(AgreementErrorCode.PROPOSAL_DRAFT_EXISTS, "다른 사용자가 초안을 수정했습니다. 최신 내용을 확인해 주세요.");
        if (request.calculationSnapshotHash()!=null && !request.calculationSnapshotHash().equals(proposal.getCalculationSnapshotHash())) {
            var summary = estimateFacade.getEstimateSummary(proposal.getReviewVersionId(), actorId);
            if (summary.pricing()==null || !request.calculationSnapshotHash().equals(summary.pricing().path("input_hash").asText())
                    || summary.supplyAmount().compareTo(request.proposedAmount())!=0)
                throw new BusinessException(AgreementErrorCode.AMOUNT_MISMATCH);
            proposal.rebindCalculation(request.calculationSnapshotHash());
        }
        Map<String, Object> before = proposalAuditValues(proposal);
        estimateFacade.invalidateProposalApproval(proposalId);
        var details = request.registrationDetails()!=null ? request.registrationDetails() : proposal.getRegistrationDetails();
        proposal.registerDetails(details);
        proposal.updateDraft(request.proposalText(), money(request.proposedAmount()), request.currency(),
                hash(request.proposalText(), request.proposedAmount(), request.currency(), proposal.getCalculationSnapshotHash(), details));
        recordAudit(projectId, "PROPOSAL_VERSION", proposalId, "UPDATED", actorId,
                before, proposalAuditValues(proposal), null, now());
        return toProposal(proposal);
    }

    @Transactional
    public DeliveryResponse recordDelivery(UUID proposalId, DeliveryCreateRequest request, UUID actorId) {
        ProposalVersion proposal = proposalRepository.findWithLockByProposalVersionId(proposalId)
                .orElseThrow(() -> new BusinessException(AgreementErrorCode.PROPOSAL_NOT_FOUND));
        UUID projectId = assertProposalAccess(proposal, actorId);
        commonFacade.assertProjectNotReadOnly(actorId, projectId);
        estimateFacade.requireApproved(request.internalApprovalId(), proposalId, proposal.getProposalContentHash());
        proposal.freeze(now());
        DeliveryRecord saved = deliveryRepository.save(DeliveryRecord.create(request.internalApprovalId(),
                request.recipient(), request.channel(), request.sentAt(), request.note(), actorId));
        recordAudit(projectId, "DELIVERY_RECORD", saved.getDeliveryRecordId(), "RECORDED", actorId,
                Map.of(), Map.of("proposalVersionId", proposalId,
                        "internalApprovalId", request.internalApprovalId(),
                        "channel", request.channel().name()), null, request.sentAt());
        return toDelivery(saved, proposalId);
    }

    public List<HistoryEvent> getHistory(UUID reviewVersionId, UUID actorId) {
        var review = changeRequestFacade.getReviewContext(reviewVersionId);
        commonFacade.assertProjectAccess(actorId, review.projectId());
        List<ProposalVersion> proposals = proposalRepository.findByReviewVersionIdOrderByProposalVersionNoDesc(reviewVersionId);
        if (proposals.isEmpty()) return List.of();
        Map<UUID, ProposalVersion> proposalById = proposals.stream().collect(Collectors.toMap(
                ProposalVersion::getProposalVersionId, Function.identity()));
        var approvals = estimateFacade.findByProposalVersionIds(proposalById.keySet());
        Map<UUID, UUID> proposalByApproval = approvals.stream().collect(Collectors.toMap(
                a -> a.internalApprovalId(), a -> a.proposalVersionId(), (a, b) -> a));
        List<DeliveryRecord> deliveries = proposalByApproval.isEmpty() ? List.of()
                : deliveryRepository.findByInternalApprovalIdInOrderBySentAtAsc(proposalByApproval.keySet());
        List<UUID> deliveryIds = deliveries.stream().map(DeliveryRecord::getDeliveryRecordId).toList();
        List<CustomerResponse> responses = deliveryIds.isEmpty() ? List.of()
                : responseRepository.findByDeliveryRecordDeliveryRecordIdInOrderByResponseConfirmedAtAsc(deliveryIds);
        List<HistoryEvent> events = new ArrayList<>();
        deliveries.forEach(d -> events.add(new HistoryEvent("DELIVERY", d.getSentAt(), d.getDeliveryRecordId(),
                "DELIVERED", d.getDeliveryRecipient())));
        responses.forEach(r -> events.add(new HistoryEvent("CUSTOMER_RESPONSE", r.getResponseConfirmedAt(),
                r.getCustomerResponseId(), r.getResponseStatus().name(), r.getResponderName())));
        return events.stream().sorted(Comparator.comparing(HistoryEvent::occurredAt)).toList();
    }

    @Transactional
    public CustomerResponseView recordResponse(UUID deliveryId, CustomerResponseCreateRequest request, UUID actorId) {
        DeliveryRecord delivery = deliveryRepository.findWithLockByDeliveryRecordId(deliveryId)
                .orElseThrow(() -> new BusinessException(AgreementErrorCode.DELIVERY_NOT_FOUND));
        var approval = estimateFacade.get(delivery.getInternalApprovalId());
        ProposalVersion proposal = requireProposal(approval.proposalVersionId());
        var review = changeRequestFacade.getReviewContext(proposal.getReviewVersionId());
        commonFacade.assertProjectAccess(actorId, review.projectId());
        commonFacade.assertProjectNotReadOnly(actorId, review.projectId());
        if (responseRepository.existsByDeliveryRecordDeliveryRecordIdAndResponseStatus(
                deliveryId, CustomerResponseStatus.APPROVED))
            throw new BusinessException(AgreementErrorCode.RESPONSE_DUPLICATE);
        validateResponseShape(request);
        List<UUID> evidenceIds = request.evidenceFileIds() == null ? List.of()
                : request.evidenceFileIds().stream().distinct().toList();
        projectFacade.validateAgreementEvidenceFiles(review.projectId(), evidenceIds);
        CustomerResponse response = responseRepository.save(CustomerResponse.create(delivery, request.status(),
                request.originalText(), request.responderName(), request.responderPosition(),
                request.confirmedAt(), actorId, now()));
        evidenceRepository.saveAll(evidenceIds.stream().map(id -> ResponseEvidence.create(response, id)).toList());
        FinalAgreementResponse agreementView = null;
        if (request.status() == CustomerResponseStatus.APPROVED) {
            commonFacade.assertCanApprove(actorId, review.projectId());
            agreementView = finalizeAgreement(response, proposal, review.projectId(), review.baselineId(),
                    request.finalAgreement(), request.confirmedAt(), actorId);
        }
        recordAudit(review.projectId(), "CUSTOMER_RESPONSE", response.getCustomerResponseId(), "RECORDED",
                actorId, Map.of(), Map.of("deliveryRecordId", deliveryId,
                        "status", response.getResponseStatus().name(),
                        "evidenceCount", evidenceIds.size()), null, response.getResponseConfirmedAt());
        return new CustomerResponseView(response.getCustomerResponseId(), deliveryId, response.getResponseStatus(),
                response.getResponseOriginalText(), response.getResponderName(), response.getResponderPosition(),
                response.getResponseConfirmedAt(), evidenceIds, agreementView);
    }

    private FinalAgreementResponse finalizeAgreement(CustomerResponse response, ProposalVersion proposal,
            UUID projectId, UUID reviewBaselineId, FinalAgreementInput input,
            OffsetDateTime finalizedAt, UUID actorId) {
        if (!projectId.equals(input.projectId()))
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "다른 프로젝트의 합의를 생성할 수 없습니다.");
        UUID baselineId = input.baselineId() == null ? reviewBaselineId : input.baselineId();
        if (!Objects.equals(reviewBaselineId, baselineId))
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "최종 합의의 기준선은 협의안이 참조한 검토 버전의 기준선과 같아야 합니다.");
        projectFacade.validateAgreementReferences(projectId, baselineId, input.documentVersionId());
        List<UUID> requestItemIds = input.items().stream().map(AgreementItemInput::requestItemId).toList();
        if (requestItemIds.stream().distinct().count() != requestItemIds.size())
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "합의 항목이 중복되었습니다.");
        changeRequestFacade.validateRequestItems(proposal.getReviewVersionId(), requestItemIds);
        Map<UUID, UUID> stableKeyByItem = new HashMap<>();
        changeRequestFacade.getReviewItems(proposal.getReviewVersionId()).items().stream()
                .filter(item -> requestItemIds.contains(item.requestItemId()))
                .forEach(item -> stableKeyByItem.put(item.requestItemId(), item.stableItemKey()));
        if (stableKeyByItem.size() != requestItemIds.size()
                || stableKeyByItem.values().stream().anyMatch(Objects::isNull)
                || new HashSet<>(stableKeyByItem.values()).size() != stableKeyByItem.size()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "합의 항목의 stableItemKey 정보가 올바르지 않습니다.");
        }
        if (agreementItemRepository.existsByStableItemKeyIn(stableKeyByItem.values())) {
            throw new BusinessException(AgreementErrorCode.ITEM_ALREADY_FINALIZED);
        }
        BigDecimal total = input.items().stream().map(AgreementItemInput::agreedAmount)
                .map(this::money).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        BigDecimal agreedAmount = money(input.agreedAmount());
        if (total.compareTo(agreedAmount) != 0)
            throw new BusinessException(AgreementErrorCode.AMOUNT_MISMATCH);
        if (proposal.getProposedAmount().compareTo(agreedAmount) != 0
                || !proposal.getProposalCurrency().equals(input.currency()))
            throw new BusinessException(AgreementErrorCode.APPROVAL_REQUIRED,
                    "승인된 협의안과 핵심 조건이 달라 재산정·재승인이 필요합니다.");
        validateCommercialDecision(input, agreedAmount);
        ChangeAgreement agreement = agreementRepository.save(ChangeAgreement.create(response, projectId,
                input.documentVersionId(), baselineId, input.commercialDecision(), agreedAmount, input.currency(),
                input.completionRequired(), input.acceptanceRequired(), finalizedAt, actorId));
        List<AgreementItem> items;
        try {
            items = agreementItemRepository.saveAllAndFlush(input.items().stream()
                    .map(i -> AgreementItem.create(agreement, i.requestItemId(),
                            stableKeyByItem.get(i.requestItemId()), i.agreedScope(),
                            money(i.agreedAmount()), i.chargeType())).toList());
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(AgreementErrorCode.ITEM_ALREADY_FINALIZED);
        }
        if (input.documentVersionId() != null) {
            projectFacade.createBaselineFromAgreement(new AgreementBaselineCommand(
                    projectId, baselineId, agreement.getChangeAgreementId(), input.documentVersionId(),
                    finalizedAt.toLocalDate(), "고객 최종 변경 합의 반영", actorId));
        }
        recordAudit(projectId, "CHANGE_AGREEMENT", agreement.getChangeAgreementId(), "FINALIZED", actorId,
                Map.of(), Map.of("commercialDecision", agreement.getAgreementCommercialDecision().name(),
                        "agreedAmount", agreement.getAgreedAmount(),
                        "currency", agreement.getAgreementCurrency(),
                        "itemCount", items.size()), null, finalizedAt);
        return toFinalAgreement(agreement, items);
    }

    private void validateResponseShape(CustomerResponseCreateRequest request) {
        if (request.status() == CustomerResponseStatus.APPROVED && request.finalAgreement() == null)
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "승인 응답에는 최종 합의가 필요합니다.");
        if (request.status() != CustomerResponseStatus.APPROVED && request.finalAgreement() != null)
            throw new BusinessException(AgreementErrorCode.INVALID_STATUS_TRANSITION,
                    "승인이 아닌 응답에는 최종 합의를 저장할 수 없습니다.");
    }

    private void validateCommercialDecision(FinalAgreementInput input, BigDecimal total) {
        boolean hasPaid = input.items().stream().anyMatch(i -> i.chargeType() == ChargeType.PAID
                && i.agreedAmount().compareTo(BigDecimal.ZERO) > 0);
        if (input.commercialDecision() == CommercialDecision.FREE && total.compareTo(BigDecimal.ZERO) != 0)
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "무상 합의 금액은 0이어야 합니다.");
        if (input.commercialDecision() == CommercialDecision.PAID && !hasPaid)
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "유상 합의에는 유상 항목이 필요합니다.");
        if (input.commercialDecision() == CommercialDecision.REJECTED)
            throw new BusinessException(AgreementErrorCode.INVALID_STATUS_TRANSITION,
                    "승인 응답을 거절 합의로 확정할 수 없습니다.");
    }

    /** B의 최신 동결본과 C의 현재 PM 확정 판단을 협의안 생성 시점에 함께 확인한다. */
    private void validateProposalSource(UUID reviewVersionId, boolean frozen, boolean latestFrozenVersion) {
        if (!frozen) {
            throw new BusinessException(AgreementErrorCode.REVIEW_NOT_FROZEN);
        }
        if (!latestFrozenVersion) {
            throw new BusinessException(AgreementErrorCode.REVIEW_NOT_CURRENT);
        }

        var reviewItems = changeRequestFacade.getReviewItems(reviewVersionId);
        List<ConfirmedJudgmentView> judgments = scopeFacade.getConfirmedJudgments(reviewVersionId);
        Map<UUID, ConfirmedJudgmentView> judgmentByItem = new HashMap<>();
        for (ConfirmedJudgmentView judgment : judgments) {
            if (judgmentByItem.put(judgment.requestItemId(), judgment) != null) {
                throw new BusinessException(AgreementErrorCode.SCOPE_JUDGMENT_REQUIRED,
                        "동일 변경 항목의 현재 범위 판단이 중복되었습니다.");
            }
        }
        var scopeItems = reviewItems.items().stream().filter(item -> {
            if (item.itemType() == null) {
                return true;
            }
            String type = item.itemType().toLowerCase(java.util.Locale.ROOT);
            if (java.util.Set.of("constraint", "deadline", "dependency").contains(type)) {
                return false;
            }
            // question 항목도 범위 판단/산정 대상(confirmation 등)으로 실제 판단이 기록된 경우에만 협의 항목에 포함한다.
            ConfirmedJudgmentView existing = judgmentByItem.get(item.requestItemId());
            return !"question".equals(type)
                    || (existing != null && existing.pmJudgmentId() != null && existing.scopeStatus() != null);
        }).toList();
        if (scopeItems.isEmpty()) {
            throw new BusinessException(AgreementErrorCode.SCOPE_JUDGMENT_REQUIRED,
                    "협의할 변경 항목이 없습니다.");
        }
        for (var item : scopeItems) {
            ConfirmedJudgmentView judgment = judgmentByItem.get(item.requestItemId());
            if (judgment == null || judgment.pmJudgmentId() == null || judgment.scopeStatus() == null) {
                throw new BusinessException(AgreementErrorCode.SCOPE_JUDGMENT_REQUIRED);
            }
            if (judgment.scopeStatus() == ScopeStatus.UNCLEAR) {
                throw new BusinessException(AgreementErrorCode.SCOPE_JUDGMENT_UNCLEAR);
            }
        }
    }

    private ProposalVersion requireProposal(UUID id) {
        return proposalRepository.findById(id)
                .orElseThrow(() -> new BusinessException(AgreementErrorCode.PROPOSAL_NOT_FOUND));
    }

    private UUID assertProposalAccess(ProposalVersion proposal, UUID actorId) {
        var review = changeRequestFacade.getReviewContext(proposal.getReviewVersionId());
        commonFacade.assertProjectAccess(actorId, review.projectId());
        return review.projectId();
    }

    private Map<String, Object> proposalAuditValues(ProposalVersion proposal) {
        return Map.of("reviewVersionId", proposal.getReviewVersionId(),
                "versionNo", proposal.getProposalVersionNo(),
                "amount", proposal.getProposedAmount(),
                "currency", proposal.getProposalCurrency(),
                "contentHash", proposal.getProposalContentHash());
    }

    private void recordAudit(UUID projectId, String targetType, UUID targetId, String action,
            UUID actorId, Map<String, Object> before, Map<String, Object> after,
            String reason, OffsetDateTime occurredAt) {
        UUID companyId = projectFacade.findMembershipContext(projectId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND,
                        "감사 기록을 위한 프로젝트 정보를 찾을 수 없습니다."))
                .companyId();
        commonFacade.recordAudit(new AuditRecord(companyId, projectId, targetType, targetId,
                action, actorId, before, after, reason, occurredAt));
    }

    private ProposalResponse toProposal(ProposalVersion p) {
        return new ProposalResponse(p.getProposalVersionId(), p.getReviewVersionId(), p.getProposalVersionNo(),
                p.getProposalText(), p.getProposedAmount(), p.getProposalCurrency(), p.getProposalContentHash(),
                p.getFrozenAt() == null ? ProposalStatus.DRAFT : ProposalStatus.DELIVERED,
                p.getFrozenAt(), p.getCreatedAt(), p.getCreatedBy(), p.getCalculationSnapshotHash(), p.getRegistrationDetails());
    }

    private DeliveryResponse toDelivery(DeliveryRecord d, UUID proposalId) {
        return new DeliveryResponse(d.getDeliveryRecordId(), proposalId, d.getInternalApprovalId(),
                d.getDeliveryRecipient(), d.getDeliveryChannel(), d.getSentAt(), d.getDeliveryNote(), d.getCreatedBy());
    }

    private FinalAgreementResponse toFinalAgreement(ChangeAgreement a, List<AgreementItem> items) {
        return new FinalAgreementResponse(a.getChangeAgreementId(), a.getProjectId(),
                a.getAgreementCommercialDecision(), a.getAgreedAmount(), a.getAgreementCurrency(),
                a.getCompletionRequired(), a.getAcceptanceRequired(), a.getFinalizedAt(), items.stream()
                .map(i -> new AgreementItemResponse(i.getAgreementItemId(), i.getRequestItemId(),
                        i.getAgreedScope(), i.getAgreedAmount(), i.getChargeType())).toList());
    }

    private BigDecimal money(BigDecimal value) {
        return value.setScale(2, java.math.RoundingMode.UNNECESSARY);
    }

    private OffsetDateTime now() { return OffsetDateTime.now(clock); }

    private String hash(String text, BigDecimal amount, String currency, String snapshotHash, RegistrationDetails details) {
        if (details == null) return hash(text, amount, currency, snapshotHash);
        try { return hash(text + "\nregistration:" + objectMapper.writeValueAsString(details), amount, currency, snapshotHash); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalArgumentException("invalid registration details", ex); }
    }
    private String hash(String text, BigDecimal amount, String currency) { return hash(text,amount,currency,null); }
    private String hash(String text, BigDecimal amount, String currency, String snapshotHash) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (text + "\n" + money(amount).toPlainString() + "\n" + currency + (snapshotHash==null ? "" : "\ncalc:"+snapshotHash))
                            .getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
