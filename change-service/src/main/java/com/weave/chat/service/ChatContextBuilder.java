package com.weave.chat.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.changerequest.dto.ChangeRequestDetailResponse;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.chat.dto.ChatDtos.ChatAnalysisContext;
import com.weave.chat.dto.ChatDtos.ChatContextEstimate;
import com.weave.chat.dto.ChatDtos.ChatContextEstimateLine;
import com.weave.chat.dto.ChatDtos.ChatContextEvidence;
import com.weave.chat.dto.ChatDtos.ChatContextItem;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.BusinessException;
import com.weave.run.facade.OrchestrationFacade;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.facade.ScopeFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatContextBuilder {

    private final ChangeRequestFacade changeRequestFacade;
    private final ScopeFacade scopeFacade;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final EstimateFacade estimateFacade;
    private final OrchestrationFacade orchestrationFacade;
    private final ChangeProjectGateway changeProjectGateway;
    private final ChangeIdentityGateway changeIdentityGateway;

    public record BuiltContext(
            UUID reviewVersionId,
            UUID baselineId,
            ChatAnalysisContext analysisContext
    ) {
    }

    public BuiltContext build(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        ChangeRequestDetailResponse detail = changeRequestFacade.getDetailForMember(projectId, changeRequestId, actorMemberId);
        UUID reviewVersionId = detail.reviewVersionId();

        ReviewContext review = reviewVersionId != null ? changeRequestFacade.getReviewContext(reviewVersionId) : null;
        UUID baselineId = review != null ? review.baselineId() : null;
        Integer baselineVersionNo = resolveBaselineVersionNo(projectId, baselineId);

        String originalText = detail.sources() == null ? "" : detail.sources().stream()
                .map(ChangeRequestDetailResponse.SourceResponse::originalText)
                .filter(t -> t != null && !t.isBlank())
                .collect(Collectors.joining("\n\n"));

        String runStatus = orchestrationFacade.runStatuses(List.of(changeRequestId)).get(changeRequestId);
        String decompStatus = null;
        String scopeStatus = null;
        String impactStatus = null;

        if (reviewVersionId != null) {
            decompStatus = latestStatus(reviewVersionId, AiAnalysisFacade.DECOMPOSITION);
            scopeStatus = latestStatus(reviewVersionId, "SCOPE");
            impactStatus = latestStatus(reviewVersionId, "IMPACT");
        }

        List<ChatContextItem> contextItems = buildItems(projectId, changeRequestId, reviewVersionId, actorMemberId);
        ChatContextEstimate estimateContext = buildEstimate(projectId, reviewVersionId, actorMemberId);

        ChatAnalysisContext ctx = new ChatAnalysisContext(
                detail.crNumber(),
                detail.title(),
                originalText,
                detail.progressStatus(),
                review != null ? review.reviewVersionNo() : null,
                review != null ? (review.frozen() ? "FROZEN" : "DRAFT") : null,
                baselineVersionNo,
                runStatus,
                decompStatus,
                scopeStatus,
                impactStatus,
                contextItems,
                estimateContext
        );
        return new BuiltContext(reviewVersionId, baselineId, ctx);
    }

    private Integer resolveBaselineVersionNo(UUID projectId, UUID baselineId) {
        if (baselineId == null) return null;
        try {
            return changeProjectGateway.findBaselineVersionNo(projectId, baselineId).orElse(null);
        } catch (RuntimeException ex) {
            log.debug("Failed to fetch baseline version for baselineId={}: {}", baselineId, ex.getMessage());
            return null;
        }
    }

    private String latestStatus(UUID reviewVersionId, String analysisType) {
        LatestAnalysisView view = aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), analysisType).get(reviewVersionId);
        return view != null ? view.latestStatus() : null;
    }

    private List<ChatContextItem> buildItems(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId) {
        if (reviewVersionId == null) {
            return List.of();
        }
        ReviewItemsResponse reviewItems = changeRequestFacade.getReviewItems(reviewVersionId);
        ScopeAnalysisResponse scopeAnalysis = scopeFacade.findScopeAnalysis(projectId, changeRequestId, actorMemberId);
        List<ConfirmedJudgmentView> judgments = scopeFacade.getConfirmedJudgments(reviewVersionId);

        Map<UUID, ScopeAnalysisResponse.Item> scopeByItem = new LinkedHashMap<>();
        if (scopeAnalysis != null && scopeAnalysis.items() != null) {
            for (ScopeAnalysisResponse.Item si : scopeAnalysis.items()) {
                scopeByItem.put(si.requestItemId(), si);
            }
        }
        Map<UUID, ConfirmedJudgmentView> judgmentByItem = new LinkedHashMap<>();
        for (ConfirmedJudgmentView j : judgments) {
            judgmentByItem.put(j.requestItemId(), j);
        }

        List<ChatContextItem> result = new ArrayList<>();
        for (ReviewItemsResponse.Item item : reviewItems.items()) {
            if (item.retiredAt() != null) {
                continue;
            }
            ScopeAnalysisResponse.Item si = scopeByItem.get(item.requestItemId());
            ConfirmedJudgmentView jv = judgmentByItem.get(item.requestItemId());

            List<ChatContextEvidence> evidences = si == null || si.evidences() == null
                    ? List.of()
                    : si.evidences().stream()
                    .filter(ev -> !ev.excluded())
                    .map(ev -> new ChatContextEvidence(
                            ev.source() != null && ev.source().documentId() != null ? ev.source().documentId().toString() : null,
                            ev.source() != null ? ev.source().documentTitle() : null,
                            ev.source() != null ? ev.source().documentVersionNo() : null,
                            ev.source() != null ? ev.source().pageNumber() : null,
                            ev.source() != null ? ev.source().paragraphRef() : null,
                            ev.source() != null && ev.source().documentChunkId() != null ? ev.source().documentChunkId().toString() : null,
                            ev.quote(),
                            ev.locationVerified()
                    ))
                    .toList();

            result.add(new ChatContextItem(
                    item.requestItemId().toString(),
                    item.itemType(),
                    item.content(),
                    null,
                    si != null && si.label() != null ? si.label().name() : null,
                    si != null ? si.rationale() : null,
                    si != null ? si.evidenceLevel() : null,
                    si != null && si.missingInfo() != null ? si.missingInfo() : List.of(),
                    si != null && si.uncertainties() != null ? si.uncertainties() : List.of(),
                    si != null ? si.approvedChangeRef() : null,
                    evidences,
                    jv != null && jv.scopeStatus() != null ? jv.scopeStatus().name() : null,
                    jv != null ? jv.judgmentReason() : null
            ));
        }
        return result;
    }

    private ChatContextEstimate buildEstimate(UUID projectId, UUID reviewVersionId, UUID actorMemberId) {
        if (reviewVersionId == null) {
            return null;
        }
        EstimateSummaryResponse summary;
        try {
            summary = estimateFacade.getEstimateSummary(reviewVersionId, actorMemberId);
        } catch (BusinessException ex) {
            return null;
        }
        if (summary == null) {
            return null;
        }
        boolean canViewInternalCost = canViewInternalCost(projectId, actorMemberId);
        List<ChatContextEstimateLine> lines = summary.lines() == null ? List.of() : summary.lines().stream()
                .map(l -> new ChatContextEstimateLine(
                        l.estimateLineId() != null ? l.estimateLineId().toString() : null,
                        l.requestItemId() != null ? l.requestItemId().toString() : null,
                        l.jobRoleCode(),
                        l.task(),
                        l.estimatedMd(),
                        l.billable(),
                        l.assumptions(),
                        l.estimateStatus()
                ))
                .toList();

        String basisNotes = summary.estimationBasis() != null
                && summary.estimationBasis().rateCards() != null
                && !summary.estimationBasis().rateCards().isEmpty()
                ? "적용 단가표 " + summary.estimationBasis().rateCards().size() + "건"
                : null;

        return new ChatContextEstimate(
                summary.totalMd(),
                summary.mdByRole(),
                summary.currency(),
                canViewInternalCost ? summary.totalCost() : null,
                summary.totalPrice(),
                canViewInternalCost ? summary.margin() : null,
                summary.supplyAmount(),
                summary.vat(),
                summary.grandTotal(),
                basisNotes,
                lines
        );
    }

    public boolean canViewInternalCost(UUID projectId, UUID actorMemberId) {
        try {
            changeIdentityGateway.assertCanApprove(actorMemberId, projectId);
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }
}
