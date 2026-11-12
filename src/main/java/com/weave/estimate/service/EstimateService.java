package com.weave.estimate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.estimate.dto.EstimateDtos.*;
import com.weave.estimate.entity.EstimateLine;
import com.weave.estimate.entity.InternalApproval;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.repository.EstimateLineRepository;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.facade.ProjectFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    private final EstimateLineRepository estimateLineRepository;
    private final InternalApprovalRepository internalApprovalRepository;
    private final ProjectFacade projectFacade;
    private final ChangeRequestFacade changeRequestFacade;
    private final CommonFacade commonFacade;
    private final Clock clock;

    /**
     * Agent 3 산정 결과(Agent3RunOutput JSON)를 파싱하여 estimate_line 테이블에 일괄 영속화
     */
    @Transactional
    public List<EstimateLineResponse> syncEstimateLinesFromAgent3(
            UUID reviewVersionId,
            JsonNode agent3Output,
            UUID actorMemberId
    ) {
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        if (actorMemberId != null) {
            commonFacade.assertProjectAccess(actorMemberId, review.projectId());
        }

        RateCardResponse rateCard = projectFacade.findCurrentRateCard(review.projectId())
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND));

        Map<String, RoleRateResponse> roleRateByCode = new HashMap<>();
        for (RoleRateResponse rr : rateCard.roleRates()) {
            roleRateByCode.put(rr.jobRoleCode().name().toUpperCase(), rr);
        }

        ReviewItemsResponse itemsResponse = changeRequestFacade.getReviewItems(reviewVersionId);
        List<ReviewItemsResponse.Item> items = itemsResponse.items();
        if (items.isEmpty()) {
            return List.of();
        }

        Map<String, UUID> itemIdMap = resolveItemMap(items);
        UUID defaultItemId = items.get(0).requestItemId();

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
                    RoleRateResponse roleRate = roleRateByCode.get(roleStr);
                    if (roleRate == null) {
                        throw new BusinessException(EstimateErrorCode.ROLE_RATE_NOT_FOUND,
                                "직무 단가를 찾을 수 없습니다: " + roleStr);
                    }

                    BigDecimal md = BigDecimal.valueOf(lineNode.path("md").asDouble(0.0));
                    validateMd(md);

                    String assumption = lineNode.path("assumption").isNull() ? null : lineNode.path("assumption").asText(null);

                    UUID targetItemId = resolveTargetItemId(lineNode, estNode, itemIdMap, defaultItemId);

                    EstimateLine line = EstimateLine.create(
                            targetItemId,
                            roleRate.roleRateId(),
                            roleRate.jobRoleId(),
                            task,
                            md,
                            roleRate.internalRate(),
                            roleRate.sellingRate(),
                            assumption,
                            "DRAFT",
                            actorMemberId,
                            now
                    );
                    toSave.add(line);
                }
            }
        }

        List<UUID> allItemIds = items.stream().map(ReviewItemsResponse.Item::requestItemId).toList();
        estimateLineRepository.deleteByRequestItemIdIn(allItemIds);

        List<EstimateLine> saved = estimateLineRepository.saveAll(toSave);

        Map<UUID, JobRoleResponse> jobRolesById = projectFacade.getJobRolesByProject(review.projectId()).stream()
                .collect(Collectors.toMap(JobRoleResponse::jobRoleId, r -> r, (a, b) -> a));

        return saved.stream().map(l -> toResponse(l, jobRolesById)).toList();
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
        Map<UUID, JobRoleResponse> jobRolesById = projectFacade.getJobRolesByProject(review.projectId()).stream()
                .collect(Collectors.toMap(JobRoleResponse::jobRoleId, r -> r, (a, b) -> a));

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

        BigDecimal margin = null;
        if (totalPrice.compareTo(BigDecimal.ZERO) > 0) {
            margin = totalPrice.subtract(totalCost).divide(totalPrice, 4, RoundingMode.HALF_UP);
        }

        return new EstimateSummaryResponse(
                totalMd,
                mdByRole,
                totalCost,
                totalPrice,
                margin,
                "KRW",
                lineResponses
        );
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

        RateCardResponse rateCard = projectFacade.findCurrentRateCard(itemContext.projectId())
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND));

        RoleRateResponse targetRoleRate = rateCard.roleRates().stream()
                .filter(rr -> rr.jobRoleId().equals(request.jobRoleId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.ROLE_RATE_NOT_FOUND));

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

        Map<UUID, JobRoleResponse> jobRolesById = projectFacade.getJobRolesByProject(itemContext.projectId()).stream()
                .collect(Collectors.toMap(JobRoleResponse::jobRoleId, r -> r, (a, b) -> a));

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
     * 특정 협의안 버전의 내부 결재 상태 조회
     */
    public InternalApprovalResponse getInternalApproval(UUID proposalVersionId) {
        InternalApproval approval = internalApprovalRepository.findByProposalVersionId(proposalVersionId)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.INTERNAL_APPROVAL_NOT_FOUND));
        return toApprovalResponse(approval);
    }

    // ===== 내부 헬퍼 메서드 =====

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

    private UUID resolveTargetItemId(JsonNode lineNode, JsonNode estNode, Map<String, UUID> itemIdMap, UUID defaultItemId) {
        JsonNode lineItemIds = lineNode.path("item_ids");
        if (lineItemIds.isArray() && !lineItemIds.isEmpty()) {
            String firstId = lineItemIds.get(0).asText();
            UUID mapped = matchUuidOrKey(firstId, itemIdMap);
            if (mapped != null) return mapped;
        }

        JsonNode estItemIds = estNode.path("item_ids");
        if (estItemIds.isArray() && !estItemIds.isEmpty()) {
            String firstId = estItemIds.get(0).asText();
            UUID mapped = matchUuidOrKey(firstId, itemIdMap);
            if (mapped != null) return mapped;
        }

        return defaultItemId;
    }

    private UUID matchUuidOrKey(String idStr, Map<String, UUID> itemIdMap) {
        if (idStr == null || idStr.isBlank()) return null;
        if (itemIdMap.containsKey(idStr)) return itemIdMap.get(idStr);
        try {
            return UUID.fromString(idStr);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private EstimateLineResponse toResponse(EstimateLine line, Map<UUID, JobRoleResponse> jobRolesById) {
        JobRoleResponse role = jobRolesById.get(line.getJobRoleId());
        String roleCode = role != null && role.jobRoleCode() != null ? role.jobRoleCode().name() : null;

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
                line.getEstimateStatus(),
                line.getEstimateEditReason(),
                line.getCreatedAt(),
                line.getCreatedBy(),
                line.getConfirmedAt(),
                line.getConfirmedBy()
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
