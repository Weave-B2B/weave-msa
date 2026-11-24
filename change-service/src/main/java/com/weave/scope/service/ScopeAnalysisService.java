package com.weave.scope.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.dto.ReviewVersionView;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisSummary;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.dto.ScopeAnalysisInput;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.integration.ScopeProjectGateway.ChunkView;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.analysis.ScopeAnalysisInputBuilder;
import com.weave.scope.analysis.ScopeAnalysisResult;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.EvidenceDetailResponse;
import com.weave.scope.dto.ScopeAnalysisComparisonResponse;
import com.weave.scope.dto.ScopeAnalysisHistoryResponse;
import com.weave.scope.dto.ScopeAnalysisRequestResponse;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * C-01: 범위 분석 실행, C-02: 범위 분석 이력 조회, C-04: 항목별 범위 분석 결과 조회, C-12: 범위 분석 결과 비교
 *
 * 분석 상태·결과 JSON은 G(ai_analysis), AI 근거는 C(item_evidence), 인용 위치는 A 청크에서 가져온다.
 * C-01은 AI 입력을 만들어 G에 넘기기까지만 한다. AI 서버로 보내고 결과를 받는 일은 G가 맡는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScopeAnalysisService {

    static final String ANALYSIS_TYPE = "SCOPE";
    static final String COMPLETED = "COMPLETED";
    static final String FAILED = "FAILED";

    private final ScopeAccessChecker scopeAccessChecker;
    private final ChangeRequestFacade changeRequestFacade;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final ScopeProjectGateway projectFacade;
    private final ScopeAnalysisResultReader resultReader;
    private final ScopeAnalysisInputBuilder inputBuilder;
    private final ItemEvidenceRepository itemEvidenceRepository;

    /**
     * CR의 현재 검토 버전을 분석 요청한다 (재호출 = 재분석, 새 분석 행)
     * 동결된 검토 버전은 새 검토 버전을 만든 뒤 분석한다. 같은 검토 버전에 진행 중인 분석이 있으면 막는다
     */
    @Transactional
    public ScopeAnalysisRequestResponse requestAnalysis(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        CurrentReviewItems current = scopeAccessChecker.requireChangeRequest(actorMemberId, projectId, changeRequestId);
        UUID reviewVersionId = current.reviewVersionId();
        if (reviewVersionId == null) {
            throw new BusinessException(ScopeErrorCode.REVIEW_NOT_STARTED);
        }
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        if (review.frozen()) {
            throw new BusinessException(ScopeErrorCode.REVIEW_VERSION_FROZEN);
        }
        if (review.baselineId() == null) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "검토 버전에 기준선이 없습니다.");
        }
        LatestAnalysisView latest = aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), ANALYSIS_TYPE).get(reviewVersionId);
        if (latest != null && inProgress(latest.latestStatus())) {
            throw new BusinessException(ScopeErrorCode.ANALYSIS_IN_PROGRESS);
        }

        ReviewItemsResponse reviewItems = changeRequestFacade.getReviewItems(reviewVersionId);
        boolean hasFunction = reviewItems.items().stream()
                .anyMatch(item -> !item.retired() && ScopeAnalysisInputBuilder.isFunction(item.itemType()));
        if (!hasFunction) {
            throw new BusinessException(ScopeErrorCode.NO_FUNCTION_ITEMS);
        }
        ObjectNode input = inputBuilder.build(
                projectId,
                changeRequestId,
                review.baselineId(),
                projectFacade.getBaselineSummary(review.baselineId()).baselineEffectiveDate(),
                reviewItems,
                changeRequestFacade.getReviewQuestions(reviewVersionId)
        );

        AiJobView job = aiAnalysisFacade.requestScopeAnalysis(reviewVersionId, actorMemberId, new ScopeAnalysisInput(input));
        return new ScopeAnalysisRequestResponse(job.aiAnalysisId(), reviewVersionId, job.status());
    }

    // 완료·실패가 아니면 진행 중 (QUEUED, 앞으로 생길 수 있는 RUNNING 등)
    private boolean inProgress(String status) {
        return status != null && !COMPLETED.equals(status) && !FAILED.equals(status);
    }

    /** aiAnalysisId가 없으면 현재 검토 버전의 가장 최근 완료 분석, 있으면 그 분석 (같은 CR의 범위 분석만) */
    public ScopeAnalysisResponse findResult(UUID projectId, UUID changeRequestId, UUID aiAnalysisId, UUID actorMemberId) {
        CurrentReviewItems current = scopeAccessChecker.requireChangeRequest(actorMemberId, projectId, changeRequestId);
        UUID reviewVersionId = current.reviewVersionId();

        LatestAnalysisView latest = reviewVersionId == null
                ? null
                : aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), ANALYSIS_TYPE).get(reviewVersionId);
        String latestStatus = latest == null ? null : latest.latestStatus();

        AiAnalysisView analysis = aiAnalysisId == null
                ? (latest == null ? null : latest.latestCompleted())
                : requireAnalysisOfChangeRequest(changeRequestId, aiAnalysisId);
        if (analysis == null) {
            return new ScopeAnalysisResponse(changeRequestId, reviewVersionId, latestStatus, null, List.of());
        }

        // 완료 전·실패한 분석은 상태만 보여 준다
        if (!COMPLETED.equals(analysis.analysisStatus())) {
            return new ScopeAnalysisResponse(changeRequestId, reviewVersionId, latestStatus,
                    toAnalysis(analysis, null), List.of());
        }
        ScopeAnalysisResult result = resultReader.read(analysis.result());
        return new ScopeAnalysisResponse(changeRequestId, reviewVersionId, latestStatus,
                toAnalysis(analysis, result.status()), toItems(result, analysis.aiAnalysisId()));
    }

    /** CR의 모든 검토 버전에 걸친 범위 분석 이력 (G 최신순 그대로). 검토 전 CR은 빈 목록 */
    public ScopeAnalysisHistoryResponse findHistory(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        scopeAccessChecker.requireChangeRequest(actorMemberId, projectId, changeRequestId);

        Map<UUID, Integer> versionNos = new LinkedHashMap<>();
        for (ReviewVersionView version : changeRequestFacade.getReviewVersions(changeRequestId)) {
            versionNos.put(version.reviewVersionId(), version.reviewVersionNo());
        }
        if (versionNos.isEmpty()) {
            return new ScopeAnalysisHistoryResponse(changeRequestId, List.of());
        }
        List<ScopeAnalysisHistoryResponse.Analysis> analyses = aiAnalysisFacade
                .getAnalysisHistory(List.copyOf(versionNos.keySet()), ANALYSIS_TYPE).stream()
                .map(a -> new ScopeAnalysisHistoryResponse.Analysis(
                        a.aiAnalysisId(),
                        a.reviewVersionId(),
                        versionNos.get(a.reviewVersionId()),
                        a.analysisStatus(),
                        a.requestedBy(),
                        a.requestedAt(),
                        a.completedAt()
                ))
                .toList();
        return new ScopeAnalysisHistoryResponse(changeRequestId, analyses);
    }

    /**
     * 두 분석을 비교한다. 둘 다 지정하거나 둘 다 비운다 (비우면 같은 CR의 최근 완료 분석 두 개: 최근 = target, 그 전 = base)
     * 항목은 stableItemKey로 맞춘다 (검토 버전이 바뀌면 요청 항목 ID가 새로 발급되므로)
     */
    public ScopeAnalysisComparisonResponse compare(UUID projectId, UUID changeRequestId, UUID baseAnalysisId,
                                                   UUID targetAnalysisId, UUID actorMemberId) {
        if ((baseAnalysisId == null) != (targetAnalysisId == null)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "baseAnalysisId와 targetAnalysisId는 함께 지정해야 합니다.");
        }
        if (baseAnalysisId != null && baseAnalysisId.equals(targetAnalysisId)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "서로 다른 두 분석을 지정해야 합니다.");
        }
        scopeAccessChecker.requireChangeRequest(actorMemberId, projectId, changeRequestId);

        AiAnalysisView base;
        AiAnalysisView target;
        if (baseAnalysisId != null) {
            base = requireCompleted(requireAnalysisOfChangeRequest(changeRequestId, baseAnalysisId));
            target = requireCompleted(requireAnalysisOfChangeRequest(changeRequestId, targetAnalysisId));
        } else {
            List<UUID> completed = latestCompletedAnalysisIds(changeRequestId);
            target = completed.isEmpty() ? null : aiAnalysisFacade.getAnalysis(completed.get(0));
            base = completed.size() < 2 ? null : aiAnalysisFacade.getAnalysis(completed.get(1));
        }
        if (base == null || target == null) {
            return new ScopeAnalysisComparisonResponse(changeRequestId, null,
                    target == null ? null : toAnalysis(target, resultReader.read(target.result()).status()), List.of());
        }

        ScopeAnalysisResult baseResult = resultReader.read(base.result());
        ScopeAnalysisResult targetResult = resultReader.read(target.result());
        return new ScopeAnalysisComparisonResponse(
                changeRequestId,
                toAnalysis(base, baseResult.status()),
                toAnalysis(target, targetResult.status()),
                compareItems(base, baseResult, target, targetResult)
        );
    }

    // 같은 CR의 모든 검토 버전에서 완료된 범위 분석 ID (최신순)
    private List<UUID> latestCompletedAnalysisIds(UUID changeRequestId) {
        List<UUID> reviewVersionIds = changeRequestFacade.getReviewVersions(changeRequestId).stream()
                .map(ReviewVersionView::reviewVersionId)
                .toList();
        if (reviewVersionIds.isEmpty()) {
            return List.of();
        }
        return aiAnalysisFacade.getAnalysisHistory(reviewVersionIds, ANALYSIS_TYPE).stream()
                .filter(a -> COMPLETED.equals(a.analysisStatus()))
                .map(AiAnalysisSummary::aiAnalysisId)
                .toList();
    }

    private AiAnalysisView requireCompleted(AiAnalysisView analysis) {
        if (!COMPLETED.equals(analysis.analysisStatus())) {
            throw new BusinessException(ScopeErrorCode.ANALYSIS_NOT_COMPLETED);
        }
        return analysis;
    }

    private List<ScopeAnalysisComparisonResponse.Item> compareItems(AiAnalysisView base, ScopeAnalysisResult baseResult,
                                                                     AiAnalysisView target, ScopeAnalysisResult targetResult) {
        // 같은 검토 버전의 두 분석이면 B를 한 번만 부른다
        Map<UUID, UUID> stableKeys = stableKeysOf(new LinkedHashSet<>(List.of(base.reviewVersionId(), target.reviewVersionId())));
        Map<UUID, ScopeAnalysisResult.Assessment> baseByKey = byStableKey(baseResult, stableKeys);
        Map<UUID, ScopeAnalysisResult.Assessment> targetByKey = byStableKey(targetResult, stableKeys);

        List<ItemEvidence> baseEvidences = itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(base.aiAnalysisId());
        List<ItemEvidence> targetEvidences = itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(target.aiAnalysisId());
        List<UUID> chunkIds = Stream.concat(baseEvidences.stream(), targetEvidences.stream())
                .map(ItemEvidence::getDocumentChunkId)
                .distinct()
                .toList();
        Map<UUID, ChunkView> chunks = chunkIds.isEmpty() ? Map.of() : projectFacade.getChunks(chunkIds);
        Map<UUID, List<ItemEvidence>> baseEvidencesByItem = baseEvidences.stream()
                .collect(Collectors.groupingBy(ItemEvidence::getRequestItemId));
        Map<UUID, List<ItemEvidence>> targetEvidencesByItem = targetEvidences.stream()
                .collect(Collectors.groupingBy(ItemEvidence::getRequestItemId));

        // target 순서, 그 뒤에 base에만 있는 항목
        Set<UUID> keys = new LinkedHashSet<>(targetByKey.keySet());
        keys.addAll(baseByKey.keySet());

        List<ScopeAnalysisComparisonResponse.Item> items = new ArrayList<>();
        for (UUID key : keys) {
            ScopeAnalysisResult.Assessment before = baseByKey.get(key);
            ScopeAnalysisResult.Assessment after = targetByKey.get(key);
            List<ItemEvidence> beforeEvidences = before == null ? List.of()
                    : baseEvidencesByItem.getOrDefault(before.requestItemId(), List.of());
            List<ItemEvidence> afterEvidences = after == null ? List.of()
                    : targetEvidencesByItem.getOrDefault(after.requestItemId(), List.of());
            List<ScopeAnalysisComparisonResponse.Evidence> added = evidencesNotIn(afterEvidences, beforeEvidences, chunks);
            List<ScopeAnalysisComparisonResponse.Evidence> removed = evidencesNotIn(beforeEvidences, afterEvidences, chunks);

            items.add(new ScopeAnalysisComparisonResponse.Item(
                    key,
                    change(before, after, added, removed),
                    before == null ? null : new ScopeAnalysisComparisonResponse.Side(before.requestItemId(), before.label()),
                    after == null ? null : new ScopeAnalysisComparisonResponse.Side(after.requestItemId(), after.label()),
                    added,
                    removed
            ));
        }
        return items;
    }

    // 요청 항목 ID → stableItemKey. 지금은 빠진(retired) 항목도 이전 분석에 있을 수 있어 이력까지 본다
    private Map<UUID, UUID> stableKeysOf(Set<UUID> reviewVersionIds) {
        Map<UUID, UUID> stableKeys = new HashMap<>();
        for (UUID reviewVersionId : reviewVersionIds) {
            for (ReviewItemsResponse.Item item : changeRequestFacade.getReviewItemHistory(reviewVersionId).items()) {
                stableKeys.put(item.requestItemId(), item.stableItemKey());
            }
        }
        return stableKeys;
    }

    // B에서 찾지 못한 항목은 요청 항목 ID를 키로 쓴다 (다른 항목과 맞춰지지 않음)
    private Map<UUID, ScopeAnalysisResult.Assessment> byStableKey(ScopeAnalysisResult result, Map<UUID, UUID> stableKeys) {
        Map<UUID, ScopeAnalysisResult.Assessment> byKey = new LinkedHashMap<>();
        for (ScopeAnalysisResult.Assessment assessment : result.assessments()) {
            byKey.put(stableKeys.getOrDefault(assessment.requestItemId(), assessment.requestItemId()), assessment);
        }
        return byKey;
    }

    // 같은 문서 청크를 가리키는 근거는 같은 근거로 본다
    private List<ScopeAnalysisComparisonResponse.Evidence> evidencesNotIn(List<ItemEvidence> evidences, List<ItemEvidence> others,
                                                                         Map<UUID, ChunkView> chunks) {
        Set<UUID> otherChunkIds = others.stream().map(ItemEvidence::getDocumentChunkId).collect(Collectors.toSet());
        return evidences.stream()
                .filter(e -> !otherChunkIds.contains(e.getDocumentChunkId()))
                .map(e -> new ScopeAnalysisComparisonResponse.Evidence(
                        e.getItemEvidenceId(),
                        e.getDocumentChunkId(),
                        e.getQuote(),
                        EvidenceDetailResponse.Source.from(chunks.get(e.getDocumentChunkId()))
                ))
                .toList();
    }

    private ScopeAnalysisComparisonResponse.Change change(ScopeAnalysisResult.Assessment before, ScopeAnalysisResult.Assessment after,
                                                          List<?> added, List<?> removed) {
        if (before == null) {
            return ScopeAnalysisComparisonResponse.Change.ADDED;
        }
        if (after == null) {
            return ScopeAnalysisComparisonResponse.Change.REMOVED;
        }
        if (before.label() != after.label()) {
            return ScopeAnalysisComparisonResponse.Change.LABEL_CHANGED;
        }
        if (!added.isEmpty() || !removed.isEmpty()) {
            return ScopeAnalysisComparisonResponse.Change.EVIDENCE_CHANGED;
        }
        return ScopeAnalysisComparisonResponse.Change.UNCHANGED;
    }

    // 다른 CR의 분석·범위 분석이 아닌 분석은 없는 분석과 같은 404 (G와 같은 message)
    private AiAnalysisView requireAnalysisOfChangeRequest(UUID changeRequestId, UUID aiAnalysisId) {
        AiAnalysisView analysis = aiAnalysisFacade.getAnalysis(aiAnalysisId);
        boolean ofChangeRequest = changeRequestFacade.getReviewVersions(changeRequestId).stream()
                .map(ReviewVersionView::reviewVersionId)
                .anyMatch(id -> id.equals(analysis.reviewVersionId()));
        if (!ANALYSIS_TYPE.equals(analysis.analysisType()) || !ofChangeRequest) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "AI 분석을 찾을 수 없습니다.");
        }
        return analysis;
    }

    private List<ScopeAnalysisResponse.Item> toItems(ScopeAnalysisResult result, UUID aiAnalysisId) {
        List<ItemEvidence> evidences = itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(aiAnalysisId);
        Map<UUID, ChunkView> chunks = evidences.isEmpty()
                ? Map.of()
                : projectFacade.getChunks(evidences.stream().map(ItemEvidence::getDocumentChunkId).distinct().toList());
        Map<UUID, List<ScopeAnalysisResponse.Evidence>> evidencesByItem = evidences.stream()
                .collect(Collectors.groupingBy(ItemEvidence::getRequestItemId,
                        Collectors.mapping(e -> toEvidence(e, chunks.get(e.getDocumentChunkId())), Collectors.toList())));

        return result.assessments().stream()
                .map(a -> new ScopeAnalysisResponse.Item(
                        a.requestItemId(),
                        a.label(),
                        a.rationale(),
                        a.evidenceLevel(),
                        a.missingInfo(),
                        a.uncertainties(),
                        a.approvedChangeRef(),
                        evidencesByItem.getOrDefault(a.requestItemId(), List.of())
                ))
                .toList();
    }

    private ScopeAnalysisResponse.Evidence toEvidence(ItemEvidence evidence, ChunkView chunk) {
        return new ScopeAnalysisResponse.Evidence(
                evidence.getItemEvidenceId(),
                evidence.getQuote(),
                evidence.getLocationVerified(),
                evidence.getExcludedAt() != null,
                EvidenceDetailResponse.Source.from(chunk)
        );
    }

    private ScopeAnalysisResponse.Analysis toAnalysis(AiAnalysisView analysis, String resultStatus) {
        return new ScopeAnalysisResponse.Analysis(
                analysis.aiAnalysisId(),
                analysis.reviewVersionId(),
                analysis.analysisStatus(),
                resultStatus,
                analysis.requestedBy(),
                analysis.requestedAt(),
                analysis.completedAt()
        );
    }
}
