package com.weave.estimate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.dto.EstimateDtos.*;
import com.weave.estimate.dto.ImpactAnalysisDtos.EstimateApplicationStatus;
import com.weave.estimate.dto.EstimateChanged;
import com.weave.estimate.entity.EstimateLine;
import com.weave.estimate.entity.InternalApproval;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.repository.EstimateLineRepository;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.estimate.integration.EstimateProjectGateway.JobRoleView;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.estimate.integration.EstimateProjectGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * D. 영향 파악 및 내부 의사결정 — 유스케이스(비즈니스 로직)
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EstimateService {

    public record ImpactSyncResult(
            EstimateApplicationStatus applicationStatus,
            List<EstimateLineResponse> lines) {}

    private final EstimateLineRepository estimateLineRepository;
    private final InternalApprovalRepository internalApprovalRepository;
    private final EstimateProjectGateway projectFacade;
    private final ChangeRequestFacade changeRequestFacade;
    private final EstimateAuthorizationGateway commonFacade;
    private final ObjectProvider<AgreementFacade> agreementFacadeProvider;
    private final Clock clock;
    private final org.springframework.context.ApplicationEventPublisher events;

    /** 계산식 v1 공식 계산기. 단위 테스트에서 직접 생성한 경우에는 없을 수 있다(기존 인건비 합계만 반환). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private EstimateCalculationService calculationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.weave.estimate.repository.EstimateCalculationSnapshotRepository calculationSnapshots;
    private static final com.fasterxml.jackson.databind.ObjectMapper CALC_JSON = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

    /**
     * Agent 3 산정 결과(Agent3RunOutput JSON)를 파싱하여 estimate_line 테이블에 일괄 영속화
     */
    @Transactional
    public List<EstimateLineResponse> syncEstimateLinesFromAgent3(
            UUID reviewVersionId,
            JsonNode agent3Output,
            UUID actorMemberId
    ) {
        return syncEstimateLines(reviewVersionId, agent3Output, actorMemberId, false).lines();
    }

    /** Standalone analysis may keep an AI candidate without replacing protected PM work. */
    @Transactional
    public ImpactSyncResult syncImpactAnalysisCandidate(UUID reviewVersionId, JsonNode output, UUID actorMemberId) {
        return syncEstimateLines(reviewVersionId, output, actorMemberId, true);
    }

    private ImpactSyncResult syncEstimateLines(UUID reviewVersionId, JsonNode agent3Output,
                                               UUID actorMemberId, boolean preserveProtected) {
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        if (actorMemberId != null) {
            commonFacade.assertProjectAccess(actorMemberId, review.projectId());
        }

        if (agent3Output.path("estimates").isArray() && agent3Output.path("estimates").isEmpty()) {
            List<UUID> ids = changeRequestFacade.getReviewItems(reviewVersionId).items().stream()
                    .map(ReviewItemsResponse.Item::requestItemId).toList();
            ImpactSyncResult protectedResult = preserveProtectedLines(ids, preserveProtected);
            if (protectedResult != null) return protectedResult;
            estimateLineRepository.deleteByRequestItemIdInAndEstimateStatus(ids, "DRAFT");
            return applied(List.of());
        }
        RateCardSnapshot rateCard = resolveRateCard(review.projectId(), agent3Output);

        Map<String, RoleRate> roleRateByCode = new HashMap<>();
        for (RoleRate rr : rateCard.roleRates()) {
            roleRateByCode.put(rr.jobRoleCode().toUpperCase(), rr);
        }

        ReviewItemsResponse itemsResponse = changeRequestFacade.getReviewItems(reviewVersionId);
        List<ReviewItemsResponse.Item> items = itemsResponse.items();
        if (items.isEmpty()) {
            return applied(List.of());
        }

        Map<String, UUID> itemIdMap = resolveItemMap(items);

        OffsetDateTime now = OffsetDateTime.now(clock);
        List<EstimateLine> toSave = new ArrayList<>();

        JsonNode estimatesNode = agent3Output.path("estimates");
        if (estimatesNode.isArray()) {
            for (JsonNode estNode : estimatesNode) {
                JsonNode linesNode = estNode.path("lines");
                if (!linesNode.isArray()) continue;

                for (JsonNode lineNode : linesNode) {
                    String task = lineNode.path("task").asText("");
                    if (task.isBlank()) continue;

                    String roleStr = lineNode.path("role").asText("").toUpperCase();
                    RoleRate roleRate = roleRateByCode.get(roleStr);
                    if (roleRate == null) {
                        throw new BusinessException(EstimateErrorCode.ROLE_RATE_NOT_FOUND,
                                "직무 단가를 찾을 수 없습니다: " + roleStr);
                    }

                    BigDecimal md = BigDecimal.valueOf(lineNode.path("md").asDouble(0.0));
                    validateMd(md);

                    String assumption = lineNode.path("assumption").isNull() ? null : lineNode.path("assumption").asText(null);
                    String sharedWorkKey = lineNode.path("shared_work_key").isNull() ? null : lineNode.path("shared_work_key").asText(null);
                    JsonNode lineItemIds = lineNode.path("item_ids");
                    UUID targetItemId = resolveTargetItemId(lineNode, estNode, itemIdMap, items);

                    EstimateLine line = EstimateLine.create(
                            targetItemId,
                            roleRate.roleRateId(),
                            roleRate.jobRoleId(),
                            task,
                            md,
                            roleRate.internalRate(),
                            roleRate.sellingRate(),
                            assumption,
                            sharedWorkKey,
                            "DRAFT",
                            actorMemberId,
                            now
                    );
                    JsonNode ids = lineItemIds.isArray() && !lineItemIds.isEmpty()
                            ? lineItemIds : estNode.path("item_ids");
                    List<UUID> linked = new ArrayList<>();
                    if (ids.isArray()) {
                        for (JsonNode id : ids) linked.add(matchUuidOrKey(id.asText(), itemIdMap));
                    }
                    line.linkItems(linked.isEmpty() ? List.of(targetItemId) : linked);
                    toSave.add(line);
                }
            }
        }

        List<UUID> allItemIds = items.stream().map(ReviewItemsResponse.Item::requestItemId).toList();
        List<EstimateLine> existingDrafts = estimateLineRepository.findByRequestItemIdInAndEstimateStatus(allItemIds, "DRAFT");
        boolean hasPmEdited = existingDrafts.stream()
                .anyMatch(l -> l.getEstimateEditReason() != null && !l.getEstimateEditReason().isBlank());
        if (hasPmEdited && sameLines(existingDrafts, toSave)) {
            Map<UUID, JobRoleView> roles = projectFacade.getJobRolesByProject(review.projectId()).stream()
                    .collect(Collectors.toMap(JobRoleView::jobRoleId, r -> r));
            captureCalculation(reviewVersionId, agent3Output, actorMemberId);
            return applied(existingDrafts.stream().map(l -> toResponse(l, roles)).toList());
        }
        ImpactSyncResult protectedResult = preserveProtectedLines(allItemIds, preserveProtected);
        if (protectedResult != null) return protectedResult;
        estimateLineRepository.deleteByRequestItemIdInAndEstimateStatus(allItemIds, "DRAFT");

        List<EstimateLine> saved = estimateLineRepository.saveAll(toSave);

        Map<UUID, JobRoleView> jobRolesById = projectFacade.getJobRolesByProject(review.projectId()).stream()
                .collect(Collectors.toMap(JobRoleView::jobRoleId, r -> r, (a, b) -> a));

        captureCalculation(reviewVersionId, agent3Output, actorMemberId);
        return applied(saved.stream().map(l -> toResponse(l, jobRolesById)).toList());
    }

    /**
     * 특정 검토 버전의 영향 산정 요약 정보 및 작업 라인 목록 조회
     */
    public EstimateSummaryResponse getEstimateSummary(UUID reviewVersionId, UUID actorMemberId) {
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        if (actorMemberId != null) {
            commonFacade.assertProjectAccess(actorMemberId, review.projectId());
        }

        ReviewItemsResponse itemsResponse = changeRequestFacade.getReviewItems(reviewVersionId);
        List<UUID> itemIds = itemsResponse.items().stream().map(ReviewItemsResponse.Item::requestItemId).toList();
        if (itemIds.isEmpty()) {
            return emptySummary();
        }

        List<EstimateLine> lines = estimateLineRepository.findByRequestItemIdIn(itemIds);
        Map<UUID, JobRoleView> jobRolesById = projectFacade.getJobRolesByProject(review.projectId()).stream()
                .collect(Collectors.toMap(JobRoleView::jobRoleId, r -> r, (a, b) -> a));

        List<EstimateLineResponse> lineResponses = lines.stream()
                .map(l -> toResponse(l, jobRolesById))
                .toList();

        BigDecimal totalMd = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal totalPrice = BigDecimal.ZERO;
        Map<String, BigDecimal> mdByRole = new LinkedHashMap<>();

        for (EstimateLineResponse lr : lineResponses) {
            totalMd = totalMd.add(lr.estimatedMd());
            totalCost = totalCost.add(lr.internalAmount());
            totalPrice = totalPrice.add(lr.sellingAmount());
            String roleCode = lr.jobRoleCode() != null ? lr.jobRoleCode() : "UNKNOWN";
            mdByRole.put(roleCode, mdByRole.getOrDefault(roleCode, BigDecimal.ZERO).add(lr.estimatedMd()));
        }

        // 합계는 행별 반올림 값의 합이 아니라 미반올림 합을 1회 반올림한다(계산식 v1, assertMatchesAgent3와 같은 기준).
        totalCost = lines.stream().map(l -> l.getEstimatedMd().multiply(l.getInternalRateSnapshot()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP);
        totalPrice = lines.stream().map(l -> l.getEstimatedMd().multiply(l.getSellingRateSnapshot()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP);

        BigDecimal margin = null;
        if (totalPrice.compareTo(BigDecimal.ZERO) > 0) {
            margin = totalPrice.subtract(totalCost).divide(totalPrice, 4, RoundingMode.HALF_UP);
        }

        var calculation = savedCalculation(reviewVersionId);
        if (calculation == null || !matchesLines(calculation, lineResponses)) calculation = calculate(lines, lineResponses, null);
        if (calculation == null || calculation.pricing() == null) {
            return new EstimateSummaryResponse(totalMd, mdByRole, totalCost, totalPrice, margin, "KRW", lineResponses);
        }
        var pricing = calculation.pricing();
        // scheduleDays·estimatedCompletionDate는 지연 일수·완료일 자리다. 배정·계획 정보가 없어 계산하지 않는다.
        return new EstimateSummaryResponse(totalMd, mdByRole, totalCost, totalPrice, margin, "KRW", lineResponses,
                BigDecimal.valueOf(pricing.subtotal()), BigDecimal.valueOf(pricing.discountAmount()),
                BigDecimal.valueOf(pricing.contingencyAmount()), BigDecimal.valueOf(pricing.supplyAmount()),
                BigDecimal.valueOf(pricing.vatAmount()), BigDecimal.valueOf(pricing.totalWithVat()), null, null, pricingNode(calculation));
    }

    /** 현재 저장된 산정 라인(PM 수정 반영)으로 계산식 v1 스냅샷을 만든다. 라인이 없으면 null. */
    public com.weave.estimate.dto.CalculationDtos.CalculationResponse calculateForReview(
            UUID reviewVersionId, UUID actorMemberId,
            com.weave.estimate.dto.CalculationDtos.PreviousInput previous) {
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        if (actorMemberId != null) {
            commonFacade.assertProjectAccess(actorMemberId, review.projectId());
        }
        List<UUID> itemIds = changeRequestFacade.getReviewItems(reviewVersionId).items().stream()
                .map(ReviewItemsResponse.Item::requestItemId).toList();
        if (itemIds.isEmpty()) return null;
        List<EstimateLine> lines = estimateLineRepository.findByRequestItemIdIn(itemIds);
        Map<UUID, JobRoleView> jobRolesById = projectFacade.getJobRolesByProject(review.projectId()).stream()
                .collect(Collectors.toMap(JobRoleView::jobRoleId, r -> r, (a, b) -> a));
        var responses = lines.stream().map(l -> toResponse(l, jobRolesById)).toList();
        var saved = savedCalculation(reviewVersionId);
        if (saved != null && calculationService != null) {
            return calculationService.recalculate(responses, null, previous, pricingNode(saved), false, null);
        }
        return calculate(lines, responses, previous);
    }

    /** The immutable snapshot is authoritative; a policy change requires explicit recalculation. */
    public void assertCalculationApprovable(UUID reviewVersionId) {
        if (calculationService == null) return;
        var saved = savedCalculation(reviewVersionId);
        if (saved == null) throw staleEstimate();
        calculationService.assertCurrent(pricingNode(saved));
    }

    private static JsonNode pricingNode(com.weave.estimate.dto.CalculationDtos.CalculationResponse response) {
        var node = (com.fasterxml.jackson.databind.node.ObjectNode) CALC_JSON.valueToTree(response.pricing());
        if (response.snapshot() != null) response.snapshot().forEach((k,v) -> node.set(k, CALC_JSON.valueToTree(v)));
        return node;
    }

    private com.weave.estimate.dto.CalculationDtos.CalculationResponse savedCalculation(UUID reviewId) {
        if (calculationSnapshots == null) return null;
        return calculationSnapshots.findFirstByReviewVersionIdOrderBySequenceIdDesc(reviewId).map(row -> {
            try { return CALC_JSON.readValue(row.getPayload(), com.weave.estimate.dto.CalculationDtos.CalculationResponse.class); }
            catch (Exception e) { throw staleEstimate(); }
        }).orElse(null);
    }

    private static boolean matchesLines(com.weave.estimate.dto.CalculationDtos.CalculationResponse calculation,
                                         List<EstimateLineResponse> rows) {
        if (calculation == null || calculation.pricing() == null) return false;
        var input = CALC_JSON.valueToTree(calculation.snapshot()).path("inputs").path("request");
        var expected = new ArrayList<String>();
        for (var line:input.path("lines")) {
            var rate=input.path("rate_card").path("rates").path(line.path("role").asText());
            BigDecimal sell=line.hasNonNull("sell_rate") ? line.path("sell_rate").decimalValue() : rate.path("price").decimalValue();
            BigDecimal cost=line.hasNonNull("cost_rate") ? line.path("cost_rate").decimalValue() : rate.path("cost").decimalValue();
            expected.add(line.path("role").asText()+":"+line.path("md").decimalValue().stripTrailingZeros()+":"+sell.stripTrailingZeros()+":"+cost.stripTrailingZeros());
        }
        expected.sort(String::compareTo);
        var actual=rows.stream().map(l->l.jobRoleCode()+":"+l.estimatedMd().stripTrailingZeros()+":"+l.sellingRateSnapshot().stripTrailingZeros()+":"+l.internalRateSnapshot().stripTrailingZeros()).sorted().toList();
        return expected.equals(actual);
    }

    public void captureCalculation(UUID reviewId, JsonNode output, UUID actor) {
        if (calculationService == null || calculationSnapshots == null || !output.path("pricing").isObject()) return;
        var review = changeRequestFacade.getReviewContext(reviewId);
        var response = calculationService.restore(output.path("pricing"), review.projectId());
        var metadata = new LinkedHashMap<String,Object>(response.snapshot());
        for (String field : List.of("calculated_at", "calculated_by")) {
            if (output.path("pricing").hasNonNull(field)) metadata.put(field, output.path("pricing").get(field).asText());
        }
        response = new com.weave.estimate.dto.CalculationDtos.CalculationResponse(response.status(), response.missing(), response.pricing(), response.schedule(), metadata);
        var items = changeRequestFacade.getReviewItems(reviewId).items();
        var roles = projectFacade.getJobRolesByProject(review.projectId()).stream().collect(Collectors.toMap(JobRoleView::jobRoleId, r->r));
        var rows = estimateLineRepository.findByRequestItemIdIn(items.stream().map(ReviewItemsResponse.Item::requestItemId).toList()).stream().map(l->toResponse(l,roles)).toList();
        if (!matchesLines(response, rows)) throw staleEstimate();
        String hash = output.path("pricing").path("input_hash").asText();
        var latest = calculationSnapshots.findFirstByReviewVersionIdOrderBySequenceIdDesc(reviewId);
        if (latest.isPresent() && latest.get().getInputHash().equals(hash)) return;
        try {
            calculationSnapshots.save(com.weave.estimate.entity.EstimateCalculationSnapshot.create(reviewId, hash,
                    CALC_JSON.writeValueAsString(response), actor, OffsetDateTime.now(clock)));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw staleEstimate(); }
    }

    @Transactional
    public EstimateSummaryResponse updatePricing(UUID reviewId, com.weave.estimate.dto.CalculationDtos.PricingEdit request, UUID actor) {
        var review = changeRequestFacade.getReviewContext(reviewId);
        commonFacade.assertCanApprove(actor, review.projectId());
        calculationSnapshots.lockLatest(reviewId);
        var saved = savedCalculation(reviewId);
        if (saved == null || !request.expectedInputHash().equals(saved.snapshot().get("input_hash"))) throw staleEstimate();
        var summary = getEstimateSummary(reviewId, actor);
        if (summary.lines().stream().anyMatch(l -> "CONFIRMED".equals(l.estimateStatus()))) throw staleEstimate();
        var calculated = calculationService.recalculate(summary.lines(), null,
                new com.weave.estimate.dto.CalculationDtos.PreviousInput(saved.pricing().totalMd()==null?null:new BigDecimal(saved.pricing().totalMd()), BigDecimal.valueOf(saved.pricing().supplyAmount())),
                pricingNode(saved), true, request.adjustments());
        var output = CALC_JSON.createObjectNode(); output.set("pricing", pricingNode(calculated));
        captureCalculation(reviewId, output, actor);
        events.publishEvent(new com.weave.estimate.dto.EstimateChanged(reviewId, actor, request.reason(), request.expectedInputHash()));
        return getEstimateSummary(reviewId, actor);
    }

    private com.weave.estimate.dto.CalculationDtos.CalculationResponse calculate(
            List<EstimateLine> lines, List<EstimateLineResponse> responses,
            com.weave.estimate.dto.CalculationDtos.PreviousInput previous) {
        if (calculationService == null || lines.isEmpty()) return null;
        BigDecimal hoursPerMd = lines.stream().map(EstimateLine::getRoleRateId).filter(java.util.Objects::nonNull)
                .findFirst().flatMap(projectFacade::findRateCardByRoleRateId)
                .map(RateCardSnapshot::hoursPerMd).orElse(null);
        return calculationService.calculateForLines(responses, hoursPerMd, previous);
    }

    /**
     * PM 수동 산정 라인 수정 (D-03)
     */
    @Transactional
    public EstimateLineResponse updateEstimateLine(
            UUID estimateLineId,
            EstimateLineUpdateRequest request,
            UUID actorMemberId
    ) {
        EstimateLine line = estimateLineRepository.findById(estimateLineId)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.LINE_NOT_FOUND));

        RequestItemContext itemContext = changeRequestFacade.getRequestItemContext(line.getRequestItemId());
        if (actorMemberId != null) {
            commonFacade.assertProjectAccess(actorMemberId, itemContext.projectId());
        }

        if ("CONFIRMED".equals(line.getEstimateStatus())) {
            throw new BusinessException(EstimateErrorCode.LINE_ALREADY_CONFIRMED);
        }

        validateMd(request.estimatedMd());

        RateCardSnapshot rateCard = null;
        if (line.getRoleRateId() != null) {
            rateCard = projectFacade.findRateCardByRoleRateId(line.getRoleRateId()).orElse(null);
        }
        if (rateCard == null) {
            throw new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND,
                    "원래 산정에 사용한 단가표를 찾을 수 없습니다. 현재 단가표로 대체할 수 없습니다.");
        }

        RoleRate targetRoleRate = rateCard.roleRates().stream()
                .filter(rr -> rr.jobRoleId().equals(request.jobRoleId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.ROLE_RATE_NOT_FOUND));

        if (request.roleRateId() != null && !request.roleRateId().equals(targetRoleRate.roleRateId())) {
            throw new BusinessException(EstimateErrorCode.ROLE_RATE_NOT_FOUND,
                    "roleRateId는 최초 단가표에서 선택한 직군의 단가와 일치해야 합니다.");
        }
        boolean changed = !Objects.equals(line.getTask(), request.task())
                || !Objects.equals(line.getJobRoleId(), targetRoleRate.jobRoleId())
                || line.getEstimatedMd().compareTo(request.estimatedMd()) != 0
                || !Objects.equals(line.getAssumptions(), request.assumptions());
        line.update(
                request.task(),
                targetRoleRate.jobRoleId(),
                targetRoleRate.roleRateId(),
                request.estimatedMd(),
                targetRoleRate.internalRate(),
                targetRoleRate.sellingRate(),
                request.assumptions(),
                request.estimateEditReason()
        );

        Map<UUID, JobRoleView> jobRolesById = projectFacade.getJobRolesByProject(itemContext.projectId()).stream()
                .collect(Collectors.toMap(JobRoleView::jobRoleId, r -> r, (a, b) -> a));

        if (changed && events != null) events.publishEvent(new EstimateChanged(itemContext.reviewVersionId(), actorMemberId,
                request.estimateEditReason()));
        return toResponse(line, jobRolesById);
    }

    /**
     * PM 최종 승인 시 내부 승인(InternalApproval) 레코드 생성
     */
    @Transactional
    public InternalApprovalResponse createInternalApproval(
            UUID proposalVersionId,
            UUID companyMemberId,
            UUID requesterMemberId,
            String approvalReason,
            String approvedContentHash
    ) {
        if (internalApprovalRepository.existsByProposalVersionId(proposalVersionId)) {
            throw new BusinessException(EstimateErrorCode.INTERNAL_APPROVAL_ALREADY_EXISTS);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        InternalApproval approval = InternalApproval.createApproved(
                proposalVersionId,
                companyMemberId,
                requesterMemberId,
                approvalReason,
                approvedContentHash,
                now
        );

        InternalApproval saved = internalApprovalRepository.save(approval);
        return toApprovalResponse(saved);
    }

    /**
     * PM 최종 승인 시 해당 검토 버전의 모든 산정 라인을 확정(CONFIRMED) 상태로 전환하여 잠금
     */
    @Transactional
    public void confirmEstimateLines(UUID reviewVersionId, UUID actorMemberId) {
        ReviewItemsResponse itemsResponse = changeRequestFacade.getReviewItems(reviewVersionId);
        List<UUID> itemIds = itemsResponse.items().stream()
                .map(ReviewItemsResponse.Item::requestItemId)
                .toList();
        if (itemIds.isEmpty()) return;

        List<EstimateLine> lines = estimateLineRepository.findByRequestItemIdIn(itemIds);
        OffsetDateTime now = OffsetDateTime.now(clock);
        for (EstimateLine line : lines) {
            line.confirm(actorMemberId, now);
        }
        estimateLineRepository.saveAll(lines);
    }

    @Transactional
    public InternalApprovalResponse approveProposal(UUID proposalVersionId, ApprovalRequest request, UUID actorMemberId) {
        var proposal = agreementFacadeProvider.getObject().getProposalForApproval(proposalVersionId, actorMemberId);
        var review = changeRequestFacade.getReviewContext(proposal.reviewVersionId());
        commonFacade.assertCanApprove(actorMemberId, review.projectId());
        if (!request.expectedContentHash().equals(proposal.contentHash())) {
            throw new BusinessException(EstimateErrorCode.APPROVAL_CONTENT_MISMATCH);
        }
        var summary = getEstimateSummary(proposal.reviewVersionId(), actorMemberId);
        assertCalculationApprovable(proposal.reviewVersionId());
        if (proposal.calculationSnapshotHash()!=null && (summary.pricing()==null
                || !proposal.calculationSnapshotHash().equals(summary.pricing().path("input_hash").asText()))) throw staleEstimate();
        BigDecimal proposed = summary.supplyAmount() == null ? summary.totalPrice() : summary.supplyAmount();
        if (proposed.compareTo(proposal.proposedAmount()) != 0 || !"KRW".equals(proposal.currency())) {
            throw staleEstimate(); // an E text edit may be reapproved; a new price requires re-estimation
        }
        var history = internalApprovalRepository.findByProposalVersionIdIn(List.of(proposalVersionId));
        for (var approval : history) {
            if ("APPROVED".equals(approval.getInternalApprovalStatus())
                    && request.expectedContentHash().equals(approval.getApprovedContentHash())) return toApprovalResponse(approval);
        }
        history.stream().filter(a -> "APPROVED".equals(a.getInternalApprovalStatus())).forEach(InternalApproval::supersede);
        var now = OffsetDateTime.now(clock);
        var saved = internalApprovalRepository.save(InternalApproval.createApproved(proposalVersionId, actorMemberId,
                actorMemberId, request.reason(), request.expectedContentHash(), now));
        confirmEstimateLines(proposal.reviewVersionId(), actorMemberId);
        return toApprovalResponse(saved);
    }

    @Transactional
    public void invalidateProposalApproval(UUID proposalId) {
        internalApprovalRepository.findByProposalVersionIdIn(List.of(proposalId)).stream()
                .filter(a -> "APPROVED".equals(a.getInternalApprovalStatus())).forEach(InternalApproval::supersede);
    }

    /**
     * 특정 협의안 버전의 내부 결재 상태 조회 (요청자 프로젝트 접근 권한 검증 포함)
     */
    public InternalApprovalResponse getInternalApproval(UUID proposalVersionId, UUID actorMemberId) {
        if (actorMemberId != null && agreementFacadeProvider != null) {
            AgreementFacade agreementFacade = agreementFacadeProvider.getIfAvailable();
            if (agreementFacade != null) {
                agreementFacade.getProposal(proposalVersionId, actorMemberId);
            }
        }
        InternalApproval approval = internalApprovalRepository.findByProposalVersionId(proposalVersionId)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.INTERNAL_APPROVAL_NOT_FOUND));
        return toApprovalResponse(approval);
    }

    public InternalApprovalResponse getInternalApproval(UUID proposalVersionId) {
        return getInternalApproval(proposalVersionId, null);
    }

    /** Validate the exact snapshot before asking for review and again before approving.
     * PM edits must be reflected in a newly generated Agent 3 result, never appended at approval time.
     */
    public void assertMatchesAgent3(UUID reviewVersionId, JsonNode output, UUID actorMemberId) {
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        commonFacade.assertProjectAccess(actorMemberId, review.projectId());
        var items = changeRequestFacade.getReviewItems(reviewVersionId).items();
        var workbookSource = output.path("impact_workbook").path("source");
        UUID workbookVersion = null;
        if (workbookSource.hasNonNull("documentVersionId")) {
            try { workbookVersion = UUID.fromString(workbookSource.path("documentVersionId").asText()); }
            catch (IllegalArgumentException e) { throw staleEstimate(); }
        }
        projectFacade.assertImpactWorkbookCurrent(review.projectId(), workbookVersion,
                workbookSource.hasNonNull("sha256") ? workbookSource.path("sha256").asText() : null);
        var map = resolveItemMap(items);
        var actual = estimateLineRepository.findByRequestItemIdIn(items.stream()
                .map(ReviewItemsResponse.Item::requestItemId).toList());
        Map<UUID, String> roles = projectFacade.getJobRolesByProject(review.projectId()).stream()
                .collect(Collectors.toMap(JobRoleView::jobRoleId, r -> r.jobRoleCode()));
        List<String> expectedKeys = new ArrayList<>();
        BigDecimal price = BigDecimal.ZERO, cost = BigDecimal.ZERO;
        for (JsonNode estimate : output.path("estimates")) {
            if ("not_estimable".equals(estimate.path("status").asText())) {
                throw staleEstimate();
            }
            for (JsonNode line : estimate.path("lines")) {
                UUID primary = resolveTargetItemId(line, estimate, map, items);
                JsonNode ids = line.path("item_ids").isArray() && !line.path("item_ids").isEmpty()
                        ? line.path("item_ids") : estimate.path("item_ids");
                List<UUID> linked = new ArrayList<>();
                if (ids.isArray()) {
                    validateAllItemIds(ids, map);
                    for (JsonNode id : ids) linked.add(matchUuidOrKey(id.asText(), map));
                }
                if (linked.isEmpty()) linked.add(primary);
                expectedKeys.add(snapshotKey(line.path("task").asText(), line.path("role").asText(),
                        line.path("md").decimalValue(), line.path("assumption").asText(""),
                        line.path("shared_work_key").asText(""), linked));
            }
            if (!estimate.path("totals").path("price").isNumber()
                    || !estimate.path("totals").path("cost").isNumber()) throw staleEstimate();

        }
        List<String> actualKeys = actual.stream().map(l -> snapshotKey(l.getTask(), roles.get(l.getJobRoleId()),
                l.getEstimatedMd(), l.getAssumptions(), l.getSharedWorkKey(), l.getLinkedItemIds())).sorted().toList();
        BigDecimal actualPrice = actual.stream().map(l -> l.getEstimatedMd().multiply(l.getSellingRateSnapshot()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP);
        BigDecimal actualCost = actual.stream().map(l -> l.getEstimatedMd().multiply(l.getInternalRateSnapshot()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(0, RoundingMode.HALF_UP);
        if (!expectedKeys.stream().sorted().toList().equals(actualKeys)) throw staleEstimate();
        if (!output.path("pricing").isObject()) {
            // Legacy results remain readable, but cannot be approved as calc-v1.
            if (calculationService != null) throw staleEstimate();
            for (JsonNode estimate : output.path("estimates")) {
                price=price.add(estimate.path("totals").path("price").decimalValue());
                cost=cost.add(estimate.path("totals").path("cost").decimalValue());
            }
            if (price.compareTo(actualPrice)!=0 || cost.compareTo(actualCost)!=0) throw staleEstimate();
            return;
        }
        JsonNode pricing = output.path("pricing");
        var saved = savedCalculation(reviewVersionId);
        if (calculationService != null) {
            if (saved == null || !pricing.path("input_hash").asText().equals(saved.snapshot().get("input_hash"))) throw staleEstimate();
            var verified = calculationService.restore(pricing, review.projectId());
            if (verified.pricing().laborPrice()!=actualPrice.longValueExact() || verified.pricing().laborCost()!=actualCost.longValueExact()) throw staleEstimate();
            calculationService.assertCurrent(pricing);
        }
    }

    private BusinessException staleEstimate() {
        return new BusinessException(EstimateErrorCode.REVIEW_SNAPSHOT_STALE,
                "산정 수정 이후 Agent 3 결과와 문서를 갱신하고 최종 검토를 다시 요청해주세요.");
    }

    private String snapshotKey(String task, String role, BigDecimal md, String assumption, String shared, List<UUID> ids) {
        return java.util.Arrays.asList(task, role, md.stripTrailingZeros().toPlainString(),
                assumption == null ? "" : assumption, shared == null ? "" : shared,
                new TreeSet<>(ids).toString()).toString();
    }

    private boolean sameLines(List<EstimateLine> left, List<EstimateLine> right) {
        java.util.function.Function<EstimateLine, String> key = l -> snapshotKey(l.getTask(),
                l.getJobRoleId().toString(), l.getEstimatedMd(), l.getAssumptions(), l.getSharedWorkKey(),
                l.getLinkedItemIds()) + ":" + l.getRoleRateId() + ":" + l.getInternalRateSnapshot().stripTrailingZeros()
                + ":" + l.getSellingRateSnapshot().stripTrailingZeros();
        return left.stream().map(key).sorted().toList().equals(right.stream().map(key).sorted().toList());
    }

    private ImpactSyncResult applied(List<EstimateLineResponse> lines) {
        return new ImpactSyncResult(EstimateApplicationStatus.APPLIED, lines);
    }

    private ImpactSyncResult preserveProtectedLines(List<UUID> ids, boolean preserveProtected) {
        EstimateErrorCode protection = manualLineProtection(ids);
        if (protection == null) return null;
        if (!preserveProtected) throw new BusinessException(protection);
        var status = protection == EstimateErrorCode.LINE_ALREADY_CONFIRMED
                ? EstimateApplicationStatus.PRESERVED_CONFIRMED
                : EstimateApplicationStatus.PRESERVED_PM_EDIT;
        return new ImpactSyncResult(status, List.of());
    }

    private EstimateErrorCode manualLineProtection(List<UUID> ids) {
        if (estimateLineRepository.existsByRequestItemIdInAndEstimateStatus(ids, "CONFIRMED")) {
            return EstimateErrorCode.LINE_ALREADY_CONFIRMED;
        }
        if (estimateLineRepository.findByRequestItemIdInAndEstimateStatus(ids, "DRAFT").stream()
                .anyMatch(l -> l.getEstimateEditReason() != null && !l.getEstimateEditReason().isBlank())) {
            return EstimateErrorCode.LINE_ALREADY_EDITED_BY_PM;
        }
        return null;
    }

    // ===== 내부 헬퍼 메서드 =====

    private RateCardSnapshot resolveRateCard(UUID projectId, JsonNode agent3Output) {
        String rateCardIdStr = agent3Output.path("source").path("rate_card_id").asText("");
        if (rateCardIdStr.isBlank()) rateCardIdStr = agent3Output.path("rate_card_id").asText("");
        if (rateCardIdStr.isBlank()) {
            JsonNode estNode = agent3Output.path("estimates");
            if (estNode.isArray() && !estNode.isEmpty()) {
                rateCardIdStr = estNode.get(0).path("rate_card_id").asText("");
            }
        }

        for (JsonNode estimate : agent3Output.path("estimates")) {
            String id = estimate.path("rate_card_id").asText("");
            if (!id.isBlank() && !id.equals(rateCardIdStr)) {
                throw new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND, "산정 결과의 단가표 버전이 서로 다릅니다.");
            }
        }
        if (!rateCardIdStr.isBlank()) {
            final String targetRateCardId = rateCardIdStr;
            // 1. UUID 매칭 시도
            try {
                UUID rateCardVersionId = UUID.fromString(targetRateCardId);
                return projectFacade.findRateCardById(projectId, rateCardVersionId)
                        .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND,
                                "지정된 단가표 버전을 찾을 수 없습니다: " + targetRateCardId));
            } catch (IllegalArgumentException e) {
                throw new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND,
                        "단가표는 실제 프로젝트 단가표 UUID로 전달해야 합니다: " + targetRateCardId);
            }
        }

        return projectFacade.findCurrentRateCard(projectId)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND,
                        "프로젝트에 유효한 현재 단가표가 존재하지 않습니다."));
    }

    private void validateMd(BigDecimal md) {
        if (md == null || md.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(EstimateErrorCode.INVALID_EFFORT_MD);
        }
        BigDecimal doubled = md.multiply(BigDecimal.valueOf(2));
        if (doubled.remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO) != 0) {
            throw new BusinessException(EstimateErrorCode.INVALID_EFFORT_MD, "공수는 0.5 단위여야 합니다.");
        }
    }

    private Map<String, UUID> resolveItemMap(List<ReviewItemsResponse.Item> items) {
        Map<String, UUID> map = new HashMap<>();
        for (int i = 0; i < items.size(); i++) {
            ReviewItemsResponse.Item item = items.get(i);
            map.put(item.requestItemId().toString(), item.requestItemId());
            map.put("item-" + (i + 1), item.requestItemId());
        }
        return map;
    }

    private UUID resolveTargetItemId(JsonNode lineNode, JsonNode estNode, Map<String, UUID> itemIdMap, List<ReviewItemsResponse.Item> items) {
        JsonNode lineItemIds = lineNode.path("item_ids");
        if (lineItemIds.isArray() && !lineItemIds.isEmpty()) {
            validateAllItemIds(lineItemIds, itemIdMap);
            String firstId = lineItemIds.get(0).asText();
            UUID mapped = matchUuidOrKey(firstId, itemIdMap);
            if (mapped != null) return mapped;
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "검토 버전에 존재하지 않는 변경 항목 ID입니다: " + firstId);
        }

        JsonNode estItemIds = estNode.path("item_ids");
        if (estItemIds.isArray() && !estItemIds.isEmpty()) {
            validateAllItemIds(estItemIds, itemIdMap);
            String firstId = estItemIds.get(0).asText();
            UUID mapped = matchUuidOrKey(firstId, itemIdMap);
            if (mapped != null) return mapped;
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "검토 버전에 존재하지 않는 변경 항목 ID입니다: " + firstId);
        }

        if (items.size() == 1) {
            return items.get(0).requestItemId();
        }
        throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "여러 변경 항목이 존재할 때는 작업의 대상 item_ids를 반드시 지정해야 합니다.");
    }

    private void validateAllItemIds(JsonNode itemIdsNode, Map<String, UUID> itemIdMap) {
        for (JsonNode idNode : itemIdsNode) {
            String idStr = idNode.asText();
            if (matchUuidOrKey(idStr, itemIdMap) == null) {
                throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                        "검토 버전에 존재하지 않는 변경 항목 ID가 포함되어 있습니다: " + idStr);
            }
        }
    }

    private UUID matchUuidOrKey(String idStr, Map<String, UUID> itemIdMap) {
        if (idStr == null || idStr.isBlank()) return null;
        if (itemIdMap.containsKey(idStr)) return itemIdMap.get(idStr);
        try {
            UUID parsed = UUID.fromString(idStr);
            if (itemIdMap.containsValue(parsed)) {
                return parsed;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return null;
    }

    private EstimateLineResponse toResponse(EstimateLine line, Map<UUID, JobRoleView> jobRolesById) {
        JobRoleView role = jobRolesById.get(line.getJobRoleId());
        String roleCode = role != null && role.jobRoleCode() != null ? role.jobRoleCode() : null;

        BigDecimal internalAmount = line.getEstimatedMd()
                .multiply(line.getInternalRateSnapshot())
                .setScale(0, RoundingMode.HALF_UP);
        BigDecimal sellingAmount = line.getEstimatedMd()
                .multiply(line.getSellingRateSnapshot())
                .setScale(0, RoundingMode.HALF_UP);

        return new EstimateLineResponse(
                line.getEstimateLineId(),
                line.getRequestItemId(),
                line.getJobRoleId(),
                roleCode,
                line.getTask(),
                line.getEstimatedMd(),
                line.getInternalRateSnapshot(),
                line.getSellingRateSnapshot(),
                internalAmount,
                sellingAmount,
                line.getAssumptions(),
                line.getSharedWorkKey(),
                line.getEstimateStatus(),
                line.getEstimateEditReason(),
                line.getCreatedAt(),
                line.getCreatedBy(),
                line.getConfirmedAt(),
                line.getConfirmedBy(),
                List.copyOf(line.getLinkedItemIds())
        );
    }

    private InternalApprovalResponse toApprovalResponse(InternalApproval a) {
        return new InternalApprovalResponse(
                a.getInternalApprovalId(),
                a.getProposalVersionId(),
                a.getCompanyMemberId(),
                a.getRequesterMemberId(),
                a.getInternalApprovalStatus(),
                a.getApprovalReason(),
                a.getApprovedContentHash(),
                a.getRequestedAt(),
                a.getApprovalDecidedAt()
        );
    }

    private EstimateSummaryResponse emptySummary() {
        return new EstimateSummaryResponse(
                BigDecimal.ZERO,
                Map.of(),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                null,
                "KRW",
                List.of()
        );
    }
}
