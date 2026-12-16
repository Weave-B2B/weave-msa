package com.weave.scope.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.facade.AiResultHandler;
import com.weave.global.exception.BusinessException;
import com.weave.scope.integration.ScopeProjectGateway.ChunkView;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.analysis.ScopeAnalysisResult;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * AI 범위 분석 결과 처리기 (G AiResultHandler 구현, analysisType = SCOPE)
 *
 * G가 결과를 받으면(complete) 결과 저장 전에 이 처리기를 부른다. G의 트랜잭션에 함께 묶인다.
 * 결과를 검증하고, 하나라도 틀리면 예외를 던져 결과 전체를 반영하지 않는다 (G 결과 저장도 취소).
 * 맞으면 AI 근거를 item_evidence(출처 AI, 분석 ID)에 저장한다. 이전 분석의 근거는 지우지 않는다.
 *
 * AI 팀 확인 전이라 지금 기준(스키마 0.3.0)으로 정한 것:
 * - 근거 → 청크: locator(chunk:<청크 ID>)가 있으면 그 청크, 없으면 doc_version(문서 버전 ID)·section_id(조항)·page로 A findChunk. 못 찾거나 검토 버전의 기준선 밖이면 그 근거만 저장하지 않는다 (결과 JSON에는 남음)
 * - 같은 항목에 같은 청크 근거가 여러 개면 첫 번째만 저장
 * - conflict_type은 비움 (AI 출력에 대응 필드 없음)
 * - location_verified는 C가 직접 확인 (인용문이 청크 본문에 있는지, 공백 무시. C-07과 같은 기준)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScopeAnalysisResultHandler implements AiResultHandler {

    static final String ERROR_STATUS = "ERROR";

    private final ScopeAnalysisResultReader resultReader;
    // G 분석 서비스가 결과 처리기 목록을 주입받으므로, G Facade를 바로 주입하면 순환 참조가 된다 → 쓸 때 꺼낸다
    private final ObjectProvider<AiAnalysisFacade> aiAnalysisFacade;
    private final ChangeRequestFacade changeRequestFacade;
    private final ScopeProjectGateway projectFacade;
    private final AgreementFacade agreementFacade;
    private final ItemEvidenceRepository itemEvidenceRepository;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    private ScopeReanalysisCompletionService reanalysisCompletion;


    @Override
    public String analysisType() {
        return ScopeAnalysisService.ANALYSIS_TYPE;
    }

    @Override
    @Transactional
    public void onCompleted(UUID aiAnalysisId, UUID reviewVersionId, JsonNode output) {
        // 같은 결과가 다시 와도 근거를 두 번 저장하지 않는다 (G도 COMPLETED면 부르지 않지만, 전달 방식이 바뀔 때를 대비)
        if (itemEvidenceRepository.existsByAiAnalysisId(aiAnalysisId)) {
            return;
        }
        ScopeAnalysisResult result = resultReader.read(output);
        if (ERROR_STATUS.equals(result.status())) {
            throw invalid("AI가 오류 상태(ERROR)로 결과를 보냈습니다.");
        }

        List<UUID> itemIds = result.assessments().stream().map(ScopeAnalysisResult.Assessment::requestItemId).toList();
        requireRequestedItems(aiAnalysisId, itemIds);
        // 항목이 이 검토 버전 소속인지 (아니면 B가 예외)
        if (!itemIds.isEmpty()) {
            changeRequestFacade.validateRequestItems(reviewVersionId, itemIds);
        }
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        Map<UUID, UUID> stableKeys = stableKeysOf(reviewVersionId);
        ResolvedChunks resolved = resolveChunks(result);
        for (ScopeAnalysisResult.Assessment assessment : result.assessments()) {
            checkLabelRules(assessment, result.questionedItemIds(), review, stableKeys, resolved);
        }

        saveEvidences(aiAnalysisId, review.baselineId(), result, resolved);
        if (reanalysisCompletion != null) reanalysisCompletion.complete(aiAnalysisId, reviewVersionId);
    }

    // C는 저장할 것이 없다 (실패 기록은 G). AI 실패여도 PM은 수동 근거(C-07)·판단(C-09)으로 진행할 수 있다
    @Override
    public void onFailed(UUID aiAnalysisId, String errorCode, boolean retryable) {
        log.info("[범위 분석 실패] aiAnalysisId={}, errorCode={}, retryable={}", aiAnalysisId, errorCode, retryable);
    }

    // 결과의 항목이 분석 요청 때 보낸 항목(input_snapshot.items)인지. C-01을 거치지 않아 입력이 없으면 B 확인만 한다
    private void requireRequestedItems(UUID aiAnalysisId, List<UUID> itemIds) {
        AiAnalysisView analysis = aiAnalysisFacade.getObject().getAnalysis(aiAnalysisId);
        JsonNode input = analysis.inputSnapshot();
        if (input == null || !input.path("items").isArray()) {
            return;
        }
        Set<String> requested = new HashSet<>();
        input.path("items").forEach(item -> requested.add(item.path("item_id").asText()));
        for (UUID itemId : itemIds) {
            if (!requested.contains(itemId.toString())) {
                throw invalid("분석 요청에 없던 항목입니다: " + itemId);
            }
        }
    }

    // AI 스키마 검증과 같은 라벨 규칙을 저장 전에 한 번 더 확인한다
    private void checkLabelRules(ScopeAnalysisResult.Assessment assessment, Set<UUID> questionedItemIds,
                                 ReviewContext review, Map<UUID, UUID> stableKeys, ResolvedChunks resolved) {
        UUID itemId = assessment.requestItemId();
        if (assessment.label() == AiScopeLabel.UNCLEAR) {
            if (assessment.missingInfo().isEmpty() && !questionedItemIds.contains(itemId)) {
                throw invalid("UNCLEAR 항목에 부족한 정보나 확인 질문이 없습니다: " + itemId);
            }
            return;
        }
        if (assessment.evidence().isEmpty()) {
            throw invalid(assessment.label() + " 항목에 근거가 없습니다: " + itemId);
        }
        if (assessment.label() == AiScopeLabel.APPROVED_CHANGE) {
            if (assessment.approvedChangeRef() == null || assessment.approvedChangeRef().isBlank()) {
                throw invalid("APPROVED_CHANGE 항목에 변경합의서 참조가 없습니다: " + itemId);
            }
            // AI(Agent 2)는 기준선에 등록된 변경합의서 문서 버전을 참조로 보낸다. 그 문서가 이 항목의 근거로도 인용됐으면 승인 근거로 본다
            if (citesBaselineChangeOrder(assessment, review.baselineId(), resolved)) {
                return;
            }
            // 아니면 Weave 안에서 확정한 변경 합의 ID여야 한다 — 같은 프로젝트이고 이 항목과 연결됐는지 E가 확인한다
            try {
                agreementFacade.validateApprovedChangeReference(assessment.approvedChangeRef(), review.projectId(), stableKeys.get(itemId));
            } catch (BusinessException e) {
                if (e.getErrorCode().getStatus().value() == 404) {
                    // 없는 참조는 결과가 틀린 것이다 (없는 분석과 구분해 거부 → 실패로 남긴다)
                    throw invalid("APPROVED_CHANGE 참조가 기준선의 변경합의서나 확정 합의가 아닙니다: " + itemId);
                }
                throw e;
            }
        }
    }

    private boolean citesBaselineChangeOrder(ScopeAnalysisResult.Assessment assessment, UUID baselineId, ResolvedChunks resolved) {
        String ref = assessment.approvedChangeRef().trim();
        for (ScopeAnalysisResult.Evidence evidence : assessment.evidence()) {
            ChunkView chunk = resolved.chunkOf(evidence);
            if (chunk != null && chunk.documentVersionId() != null && ref.equalsIgnoreCase(chunk.documentVersionId().toString())
                    && CHANGE_ORDER.equals(chunk.documentType()) && chunk.baselineIds().contains(baselineId)) {
                return true;
            }
        }
        return false;
    }

    private static final String CHANGE_ORDER = "CHANGE_ORDER";

    // 근거마다 찾은 청크 — 라벨 확인과 저장이 같은 조회 결과를 쓴다
    private record ResolvedChunks(Map<ScopeAnalysisResult.Evidence, UUID> chunkIds, Map<UUID, ChunkView> chunks) {
        ChunkView chunkOf(ScopeAnalysisResult.Evidence evidence) {
            UUID id = chunkIds.get(evidence);
            return id == null ? null : chunks.get(id);
        }
    }

    private ResolvedChunks resolveChunks(ScopeAnalysisResult result) {
        Map<ScopeAnalysisResult.Evidence, UUID> chunkIds = new HashMap<>();
        for (ScopeAnalysisResult.Assessment assessment : result.assessments()) {
            for (ScopeAnalysisResult.Evidence evidence : assessment.evidence()) {
                findChunk(evidence).ifPresent(chunkId -> chunkIds.put(evidence, chunkId));
            }
        }
        Map<UUID, ChunkView> chunks = chunkIds.isEmpty()
                ? Map.of()
                : projectFacade.getChunks(chunkIds.values().stream().distinct().toList());
        return new ResolvedChunks(chunkIds, chunks);
    }

    private Map<UUID, UUID> stableKeysOf(UUID reviewVersionId) {
        Map<UUID, UUID> stableKeys = new HashMap<>();
        for (ReviewItemsResponse.Item item : changeRequestFacade.getReviewItemHistory(reviewVersionId).items()) {
            stableKeys.put(item.requestItemId(), item.stableItemKey());
        }
        return stableKeys;
    }

    private void saveEvidences(UUID aiAnalysisId, UUID baselineId, ScopeAnalysisResult result, ResolvedChunks resolved) {
        // 찾은 청크의 기준선 소속·인용문을 확인해 저장한다

        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        List<ItemEvidence> evidences = new ArrayList<>();
        int skipped = 0;
        for (ScopeAnalysisResult.Assessment assessment : result.assessments()) {
            Set<UUID> savedChunks = new HashSet<>();
            for (ScopeAnalysisResult.Evidence evidence : assessment.evidence()) {
                ChunkView chunk = resolved.chunkOf(evidence);
                if (chunk == null || !chunk.baselineIds().contains(baselineId) || !savedChunks.add(chunk.documentChunkId())) {
                    skipped++;
                    continue;
                }
                evidences.add(ItemEvidence.createAi(
                        assessment.requestItemId(),
                        chunk.documentChunkId(),
                        aiAnalysisId,
                        evidence.quote(),
                        QuoteText.isIn(evidence.quote(), chunk.chunkText()),
                        now
                ));
            }
        }
        itemEvidenceRepository.saveAll(evidences);
        if (skipped > 0) {
            log.warn("[범위 분석 결과] 청크를 찾지 못했거나 기준선 밖이거나 중복인 근거 {}개는 저장하지 않음. aiAnalysisId={}", skipped, aiAnalysisId);
        }
    }

    // locator가 "chunk:<uuid>"(AI 색인 청크)면 그 청크를 바로 쓴다. 기준선 소속·인용문은 saveEvidences가 확인한다.
    // 아니면 doc_version = BE 문서 버전 ID(UUID 문자열)와 조항·페이지로 찾는다. 둘 다 아니면 찾지 못한 것으로 본다
    private Optional<UUID> findChunk(ScopeAnalysisResult.Evidence evidence) {
        Optional<UUID> direct = evidence.chunkId();
        if (direct.isPresent()) {
            return direct;
        }
        UUID documentVersionId;
        try {
            documentVersionId = UUID.fromString(evidence.docVersion());
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
        return projectFacade.findChunk(documentVersionId, evidence.sectionId(), evidence.page());
    }

    private BusinessException invalid(String detail) {
        return new BusinessException(ScopeErrorCode.ANALYSIS_RESULT_INVALID, "AI 분석 결과 형식이 올바르지 않습니다. " + detail);
    }
}
