package com.weave.scope.service;

import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.ReviewVersionView;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.dto.ChunkView;
import com.weave.project.facade.ProjectFacade;
import com.weave.scope.analysis.ScopeAnalysisResult;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.EvidenceDetailResponse;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.repository.ItemEvidenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * C-04: 항목별 범위 분석 결과 조회
 *
 * 분석 상태·결과 JSON은 G(ai_analysis), AI 근거는 C(item_evidence), 인용 위치는 A 청크에서 가져온다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScopeAnalysisService {

    static final String ANALYSIS_TYPE = "SCOPE";
    static final String COMPLETED = "COMPLETED";

    private final ScopeAccessChecker scopeAccessChecker;
    private final ChangeRequestFacade changeRequestFacade;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final ProjectFacade projectFacade;
    private final ScopeAnalysisResultReader resultReader;
    private final ItemEvidenceRepository itemEvidenceRepository;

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
