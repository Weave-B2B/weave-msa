package com.weave.estimate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.agreement.facade.AgreementFacade;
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
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.facade.ProjectFacade;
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

    private final EstimateLineRepository estimateLineRepository;
    private final InternalApprovalRepository internalApprovalRepository;
    private final ProjectFacade projectFacade;
    private final ChangeRequestFacade changeRequestFacade;
    private final CommonFacade commonFacade;
    private final ObjectProvider<AgreementFacade> agreementFacadeProvider;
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

        RateCardResponse rateCard = resolveRateCard(review.projectId(), agent3Output);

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
                    String sharedWorkKey = lineNode.path("shared_work_key").isNull() ? null : lineNode.path("shared_work_key").asText(null);
                    JsonNode lineItemIds = lineNode.path("item_ids");
                    if (lineItemIds.isArray() && lineItemIds.size() > 1) {
                        List<String> idStrings = new ArrayList<>();
                        for (JsonNode idNode : lineItemIds) {
                            idStrings.add(idNode.asText());
                        }
                        if (sharedWorkKey == null || sharedWorkKey.isBlank()) {
                            sharedWorkKey = "shared-" + String.join("-", idStrings);
                        }
                        String sharedInfo = "[공유 작업 item_ids=" + String.join(",", idStrings) + "]";
                        assumption = assumption != null ? sharedInfo + " " + assumption : sharedInfo;
                    }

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
                    toSave.add(line);
                }
            }
        }

        List<UUID> allItemIds = items.stream().map(ReviewItemsResponse.Item::requestItemId).toList();
        if (estimateLineRepository.existsByRequestItemIdInAndEstimateStatus(allItemIds, "CONFIRMED")) {
            throw new BusinessException(EstimateErrorCode.LINE_ALREADY_CONFIRMED,
                    "이미 확정된 산정 라인이 존재하여 재동기화할 수 없습니다.");
        }
        List<EstimateLine> existingDrafts = estimateLineRepository.findByRequestItemIdInAndEstimateStatus(allItemIds, "DRAFT");
        boolean hasPmEdited = existingDrafts.stream()
                .anyMatch(l -> l.getEstimateEditReason() != null && !l.getEstimateEditReason().isBlank());
        if (hasPmEdited) {
            throw new BusinessException(EstimateErrorCode.LINE_ALREADY_EDITED_BY_PM,
                    "PM이 수정한 산정 라인이 존재하여 Agent 3 산정 결과로 자동 덮어쓸 수 없습니다.");
        }
        estimateLineRepository.deleteByRequestItemIdInAndEstimateStatus(allItemIds, "DRAFT");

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

        RateCardResponse rateCard = null;
        if (line.getRoleRateId() != null) {
            rateCard = projectFacade.findRateCardByRoleRateId(line.getRoleRateId()).orElse(null);
        }
        if (rateCard == null) {
            rateCard = projectFacade.findCurrentRateCard(itemContext.projectId())
                    .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND));
        }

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

    // ===== 내부 헬퍼 메서드 =====

    private RateCardResponse resolveRateCard(UUID projectId, JsonNode agent3Output) {
        String rateCardIdStr = agent3Output.path("rate_card_id").asText("");
        if (rateCardIdStr.isBlank()) {
            JsonNode estNode = agent3Output.path("estimates");
            if (estNode.isArray() && !estNode.isEmpty()) {
                rateCardIdStr = estNode.get(0).path("rate_card_id").asText("");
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
                // 2. 비-UUID 식별자 (예: RC-SYNTH-2026H2-v1, v1 등) -> 버전 번호 추출 매칭 시도
                Integer versionNo = extractVersionNo(targetRateCardId);
                if (versionNo != null) {
                    Optional<RateCardResponse> matched = projectFacade.findRateCardByVersionNo(projectId, versionNo);
                    if (matched.isPresent()) {
                        return matched.get();
                    }
                }
                // 지정된 rate_card_id를 찾지 못한 경우 조용히 현재 단가표로 대체하지 않고 즉시 실패
                throw new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND,
                        "지정된 단가표 버전을 찾을 수 없습니다: " + targetRateCardId);
            }
        }

        return projectFacade.findCurrentRateCard(projectId)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.RATE_CARD_NOT_FOUND,
                        "프로젝트에 유효한 현재 단가표가 존재하지 않습니다."));
    }

    private Integer extractVersionNo(String str) {
        if (str == null || str.isBlank()) return null;
        try {
            return Integer.parseInt(str);
        } catch (NumberFormatException ignored) {
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(".*[vV]([0-9]+)$").matcher(str);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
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
                line.getSharedWorkKey(),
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
