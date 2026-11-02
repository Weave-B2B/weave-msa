package com.weave.scope.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScopeAnalysisServiceTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID CHANGE_REQUEST_ID = UUID.randomUUID();
    private static final UUID REVIEW_VERSION_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID ANALYSIS_ID = UUID.randomUUID();
    // 예시 JSON(/scope/a2-output-example.json)의 항목 ID
    private static final UUID ITEM_ID = UUID.fromString("1f2e3d4c-5b6a-4978-8a6b-5c4d3e2f1a0b");
    private static final OffsetDateTime NOW = OffsetDateTime.now(ZoneOffset.UTC);

    @Mock
    private ScopeAccessChecker scopeAccessChecker;
    @Mock
    private ChangeRequestFacade changeRequestFacade;
    @Mock
    private AiAnalysisFacade aiAnalysisFacade;
    @Mock
    private ProjectFacade projectFacade;
    @Mock
    private ItemEvidenceRepository itemEvidenceRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ScopeAnalysisService service;

    @BeforeEach
    void setUp() {
        service = new ScopeAnalysisService(scopeAccessChecker, changeRequestFacade, aiAnalysisFacade, projectFacade,
                new ScopeAnalysisResultReader(), itemEvidenceRepository);
    }

    @Test
    @DisplayName("현재 검토 버전의 최근 완료 분석 결과를 항목별로 돌려준다 (AI 근거·인용 위치 포함)")
    void returnsLatestCompletedResult() throws IOException {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        AiAnalysisView completed = analysis(ANALYSIS_ID, REVIEW_VERSION_ID, "COMPLETED", example());
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "COMPLETED", completed));
        UUID chunkId = UUID.randomUUID();
        ItemEvidence evidence = aiEvidence(ITEM_ID, chunkId);
        when(itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(ANALYSIS_ID)).thenReturn(List.of(evidence));
        when(projectFacade.getChunks(List.of(chunkId))).thenReturn(Map.of(chunkId, chunk(chunkId)));

        ScopeAnalysisResponse response = service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, null, ACTOR_ID);

        assertThat(response.changeRequestId()).isEqualTo(CHANGE_REQUEST_ID);
        assertThat(response.reviewVersionId()).isEqualTo(REVIEW_VERSION_ID);
        assertThat(response.latestStatus()).isEqualTo("COMPLETED");
        assertThat(response.analysis().aiAnalysisId()).isEqualTo(ANALYSIS_ID);
        assertThat(response.analysis().analysisStatus()).isEqualTo("COMPLETED");
        assertThat(response.analysis().resultStatus()).isEqualTo("READY_FOR_REVIEW");
        assertThat(response.items()).hasSize(1);
        ScopeAnalysisResponse.Item item = response.items().get(0);
        assertThat(item.requestItemId()).isEqualTo(ITEM_ID);
        assertThat(item.label()).isEqualTo(AiScopeLabel.OUT_OF_SCOPE);
        assertThat(item.evidenceLevel()).isEqualTo("strong");
        assertThat(item.evidences()).hasSize(1);
        assertThat(item.evidences().get(0).itemEvidenceId()).isEqualTo(evidence.getItemEvidenceId());
        assertThat(item.evidences().get(0).excluded()).isFalse();
        assertThat(item.evidences().get(0).source().paragraphRef()).isEqualTo("F-11");
    }

    @Test
    @DisplayName("재분석 중이면 최근 상태는 진행 중, 결과는 직전 완료 분석")
    void inProgressShowsPreviousCompleted() throws IOException {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "QUEUED",
                analysis(ANALYSIS_ID, REVIEW_VERSION_ID, "COMPLETED", example())));

        ScopeAnalysisResponse response = service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, null, ACTOR_ID);

        assertThat(response.latestStatus()).isEqualTo("QUEUED");
        assertThat(response.analysis().aiAnalysisId()).isEqualTo(ANALYSIS_ID);
        assertThat(response.items()).hasSize(1);
        // 근거가 저장되지 않은 항목은 빈 목록, 청크는 조회하지 않는다
        assertThat(response.items().get(0).evidences()).isEmpty();
        verify(projectFacade, never()).getChunks(any());
    }

    @Test
    @DisplayName("첫 분석이 진행 중이면 상태만, 결과는 비어 있다")
    void firstAnalysisInProgress() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "QUEUED", null));

        ScopeAnalysisResponse response = service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, null, ACTOR_ID);

        assertThat(response.latestStatus()).isEqualTo("QUEUED");
        assertThat(response.analysis()).isNull();
        assertThat(response.items()).isEmpty();
    }

    @Test
    @DisplayName("분석한 적 없으면 빈 결과 (오류 아님)")
    void neverAnalyzedReturnsEmpty() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(aiAnalysisFacade.getLatestAnalyses(List.of(REVIEW_VERSION_ID), "SCOPE")).thenReturn(Map.of());

        ScopeAnalysisResponse response = service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, null, ACTOR_ID);

        assertThat(response.latestStatus()).isNull();
        assertThat(response.analysis()).isNull();
        assertThat(response.items()).isEmpty();
    }

    @Test
    @DisplayName("검토 시작 전 CR은 검토 버전 null, 빈 결과 (G를 조회하지 않음)")
    void notReviewedReturnsEmpty() {
        givenCurrentReviewVersion(null);

        ScopeAnalysisResponse response = service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, null, ACTOR_ID);

        assertThat(response.reviewVersionId()).isNull();
        assertThat(response.analysis()).isNull();
        assertThat(response.items()).isEmpty();
        verifyNoInteractions(aiAnalysisFacade);
    }

    @Test
    @DisplayName("분석 ID를 지정하면 같은 CR의 이전 검토 버전 분석도 조회한다")
    void specifiedAnalysisOfPreviousReviewVersion() throws IOException {
        UUID previousReviewVersionId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "QUEUED", null));
        when(aiAnalysisFacade.getAnalysis(ANALYSIS_ID))
                .thenReturn(analysis(ANALYSIS_ID, previousReviewVersionId, "COMPLETED", example()));
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of(
                new ReviewVersionView(REVIEW_VERSION_ID, 2, null),
                new ReviewVersionView(previousReviewVersionId, 1, NOW)));

        ScopeAnalysisResponse response = service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, ANALYSIS_ID, ACTOR_ID);

        assertThat(response.reviewVersionId()).isEqualTo(REVIEW_VERSION_ID);
        assertThat(response.latestStatus()).isEqualTo("QUEUED");
        assertThat(response.analysis().reviewVersionId()).isEqualTo(previousReviewVersionId);
        assertThat(response.items()).hasSize(1);
    }

    @Test
    @DisplayName("지정한 분석이 실패했으면 상태만, 결과는 비어 있다")
    void specifiedFailedAnalysis() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "FAILED", null));
        when(aiAnalysisFacade.getAnalysis(ANALYSIS_ID)).thenReturn(analysis(ANALYSIS_ID, REVIEW_VERSION_ID, "FAILED", null));
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID))
                .thenReturn(List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null)));

        ScopeAnalysisResponse response = service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, ANALYSIS_ID, ACTOR_ID);

        assertThat(response.analysis().analysisStatus()).isEqualTo("FAILED");
        assertThat(response.analysis().resultStatus()).isNull();
        assertThat(response.items()).isEmpty();
    }

    @Test
    @DisplayName("지정한 분석이 다른 CR의 분석이면 없는 분석과 같은 404")
    void analysisOfOtherChangeRequestReturns404() throws IOException {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "COMPLETED", null));
        when(aiAnalysisFacade.getAnalysis(ANALYSIS_ID))
                .thenReturn(analysis(ANALYSIS_ID, UUID.randomUUID(), "COMPLETED", example()));
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID))
                .thenReturn(List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null)));

        assertNotFound(() -> service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, ANALYSIS_ID, ACTOR_ID));
    }

    @Test
    @DisplayName("지정한 분석이 범위 분석이 아니면 없는 분석과 같은 404")
    void nonScopeAnalysisReturns404() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "COMPLETED", null));
        AiAnalysisView decomposition = new AiAnalysisView(ANALYSIS_ID, REVIEW_VERSION_ID, "DECOMPOSITION", "COMPLETED",
                null, null, null, false, ACTOR_ID, NOW, NOW);
        when(aiAnalysisFacade.getAnalysis(ANALYSIS_ID)).thenReturn(decomposition);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID))
                .thenReturn(List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null)));

        assertNotFound(() -> service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, ANALYSIS_ID, ACTOR_ID));
    }

    @Test
    @DisplayName("CR 확인(권한·소속)이 실패하면 그 예외를 그대로 던지고 G를 조회하지 않는다")
    void accessFailureStopsBeforeLookup() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(scopeAccessChecker).requireChangeRequest(ACTOR_ID, PROJECT_ID, CHANGE_REQUEST_ID);

        assertThatThrownBy(() -> service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, ANALYSIS_ID, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.FORBIDDEN);
        verifyNoInteractions(aiAnalysisFacade);
    }

    @Test
    @DisplayName("저장된 결과 형식이 틀리면 SCOPE_ANALYSIS_RESULT_INVALID")
    void invalidStoredResult() throws IOException {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        ObjectNode result = example();
        ((ObjectNode) result.path("meta")).put("schema_version", "0.9.0");
        givenLatest(new LatestAnalysisView(REVIEW_VERSION_ID, "COMPLETED",
                analysis(ANALYSIS_ID, REVIEW_VERSION_ID, "COMPLETED", result)));

        assertThatThrownBy(() -> service.findResult(PROJECT_ID, CHANGE_REQUEST_ID, null, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.ANALYSIS_RESULT_INVALID);
    }

    private void givenCurrentReviewVersion(UUID reviewVersionId) {
        when(scopeAccessChecker.requireChangeRequest(ACTOR_ID, PROJECT_ID, CHANGE_REQUEST_ID)).thenReturn(
                new CurrentReviewItems(CHANGE_REQUEST_ID, PROJECT_ID, reviewVersionId,
                        reviewVersionId == null ? List.of() : List.of(ITEM_ID)));
    }

    private void givenLatest(LatestAnalysisView latest) {
        when(aiAnalysisFacade.getLatestAnalyses(List.of(REVIEW_VERSION_ID), "SCOPE"))
                .thenReturn(Map.of(REVIEW_VERSION_ID, latest));
    }

    private void assertNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> {
                    assertThat(((BusinessException) e).getErrorCode()).isEqualTo(GlobalErrorCode.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("AI 분석을 찾을 수 없습니다.");
                });
    }

    private AiAnalysisView analysis(UUID id, UUID reviewVersionId, String status, JsonNode result) {
        return new AiAnalysisView(id, reviewVersionId, "SCOPE", status, null, result, null, false, ACTOR_ID, NOW,
                "COMPLETED".equals(status) ? NOW : null);
    }

    private ItemEvidence aiEvidence(UUID itemId, UUID chunkId) {
        ItemEvidence evidence = ItemEvidence.createAi(itemId, chunkId, ANALYSIS_ID, "인용문", true, NOW);
        ReflectionTestUtils.setField(evidence, "itemEvidenceId", UUID.randomUUID());
        return evidence;
    }

    private ChunkView chunk(UUID chunkId) {
        return new ChunkView(chunkId, "본문", 2, "F-11", 0, 10, UUID.randomUUID(), 1, UUID.randomUUID(),
                "기능명세서", "FUNCTIONAL_SPEC", Set.of());
    }

    private ObjectNode example() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/scope/a2-output-example.json")) {
            return (ObjectNode) objectMapper.readTree(in);
        }
    }
}
