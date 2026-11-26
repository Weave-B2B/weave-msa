package com.weave.scope.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.dto.ReviewVersionView;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisSummary;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.ScopeAnalysisInput;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.integration.ScopeProjectGateway.BaselineSummary;
import com.weave.scope.integration.ScopeProjectGateway.ChunkView;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.analysis.ScopeAnalysisInputBuilder;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.dto.ScopeAnalysisComparisonResponse;
import com.weave.scope.dto.ScopeAnalysisComparisonResponse.Change;
import com.weave.scope.dto.ScopeAnalysisHistoryResponse;
import com.weave.scope.dto.ScopeAnalysisRequestResponse;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
    private ScopeProjectGateway projectFacade;
    @Mock
    private ItemEvidenceRepository itemEvidenceRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ScopeAnalysisService service;

    @BeforeEach
    void setUp() {
        service = new ScopeAnalysisService(scopeAccessChecker, changeRequestFacade, aiAnalysisFacade, projectFacade,
                new ScopeAnalysisResultReader(), new ScopeAnalysisInputBuilder(), itemEvidenceRepository);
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

    // ===== C-01 범위 분석 실행 =====

    @Test
    @DisplayName("분석 실행: 현재 검토 버전의 항목·답변·기준선으로 AI 입력을 만들어 G에 요청하고 분석 ID를 돌려준다")
    void requestAnalysisSendsInputToG() {
        UUID baselineId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewContext(REVIEW_VERSION_ID)).thenReturn(new ReviewContext(REVIEW_VERSION_ID, PROJECT_ID, baselineId, null));
        when(aiAnalysisFacade.getLatestAnalyses(List.of(REVIEW_VERSION_ID), "SCOPE")).thenReturn(Map.of(
                REVIEW_VERSION_ID, new LatestAnalysisView(REVIEW_VERSION_ID, "COMPLETED", null)));
        when(changeRequestFacade.getReviewItems(REVIEW_VERSION_ID)).thenReturn(new ReviewItemsResponse(REVIEW_VERSION_ID,
                CHANGE_REQUEST_ID, PROJECT_ID, baselineId, List.of(new ReviewItemsResponse.Source(sourceId, "카카오페이 추가")),
                List.of(new ReviewItemsResponse.Item(ITEM_ID, UUID.randomUUID(), "카카오페이 추가", "function", sourceId, 0, 5, "AI"))));
        when(changeRequestFacade.getReviewQuestions(REVIEW_VERSION_ID)).thenReturn(List.of());
        when(projectFacade.getBaselineSummary(baselineId)).thenReturn(new BaselineSummary(baselineId, LocalDate.of(2026, 10, 5)));
        when(aiAnalysisFacade.requestScopeAnalysis(eq(REVIEW_VERSION_ID), eq(ACTOR_ID), any()))
                .thenReturn(new AiJobView(ANALYSIS_ID, "QUEUED"));

        ScopeAnalysisRequestResponse response = service.requestAnalysis(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID);

        assertThat(response).isEqualTo(new ScopeAnalysisRequestResponse(ANALYSIS_ID, REVIEW_VERSION_ID, "QUEUED"));
        ArgumentCaptor<ScopeAnalysisInput> input = ArgumentCaptor.forClass(ScopeAnalysisInput.class);
        verify(aiAnalysisFacade).requestScopeAnalysis(eq(REVIEW_VERSION_ID), eq(ACTOR_ID), input.capture());
        JsonNode payload = input.getValue().payload();
        assertThat(payload.path("context").path("baseline_id").asText()).isEqualTo(baselineId.toString());
        assertThat(payload.path("context").path("baseline_as_of").asText()).isEqualTo("2026-10-05");
        assertThat(payload.path("items").get(0).path("item_id").asText()).isEqualTo(ITEM_ID.toString());
    }

    @Test
    @DisplayName("분석 실행: 실패한 분석 뒤에는 다시 요청할 수 있다")
    void requestAnalysisAfterFailure() {
        givenRequestable("FAILED");
        when(aiAnalysisFacade.requestScopeAnalysis(eq(REVIEW_VERSION_ID), eq(ACTOR_ID), any()))
                .thenReturn(new AiJobView(ANALYSIS_ID, "QUEUED"));

        assertThat(service.requestAnalysis(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID).aiAnalysisId()).isEqualTo(ANALYSIS_ID);
    }

    @Test
    @DisplayName("분석 실행: 진행 중인 분석이 있으면 409 SCOPE_ANALYSIS_IN_PROGRESS, G에 요청하지 않는다")
    void requestAnalysisInProgressReturns409() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewContext(REVIEW_VERSION_ID)).thenReturn(new ReviewContext(REVIEW_VERSION_ID, PROJECT_ID, UUID.randomUUID(), null));
        when(aiAnalysisFacade.getLatestAnalyses(List.of(REVIEW_VERSION_ID), "SCOPE")).thenReturn(Map.of(
                REVIEW_VERSION_ID, new LatestAnalysisView(REVIEW_VERSION_ID, "QUEUED", null)));

        assertRequestError(ScopeErrorCode.ANALYSIS_IN_PROGRESS);
    }

    @Test
    @DisplayName("분석 실행: 동결된 검토 버전이면 409 SCOPE_REVIEW_VERSION_FROZEN")
    void requestAnalysisFrozenReturns409() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewContext(REVIEW_VERSION_ID))
                .thenReturn(new ReviewContext(REVIEW_VERSION_ID, PROJECT_ID, UUID.randomUUID(), NOW));

        assertRequestError(ScopeErrorCode.REVIEW_VERSION_FROZEN);
    }

    @Test
    @DisplayName("분석 실행: 검토 시작 전 CR이면 409 SCOPE_REVIEW_NOT_STARTED")
    void requestAnalysisNotStartedReturns409() {
        givenCurrentReviewVersion(null);

        assertRequestError(ScopeErrorCode.REVIEW_NOT_STARTED);
    }

    @Test
    @DisplayName("분석 실행: 기능 항목이 없으면 409 SCOPE_NO_FUNCTION_ITEMS")
    void requestAnalysisWithoutFunctionItemsReturns409() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewContext(REVIEW_VERSION_ID)).thenReturn(new ReviewContext(REVIEW_VERSION_ID, PROJECT_ID, UUID.randomUUID(), null));
        when(aiAnalysisFacade.getLatestAnalyses(List.of(REVIEW_VERSION_ID), "SCOPE")).thenReturn(Map.of());
        when(changeRequestFacade.getReviewItems(REVIEW_VERSION_ID)).thenReturn(new ReviewItemsResponse(REVIEW_VERSION_ID,
                CHANGE_REQUEST_ID, PROJECT_ID, UUID.randomUUID(), List.of(),
                List.of(new ReviewItemsResponse.Item(ITEM_ID, UUID.randomUUID(), "오픈일 유지", "deadline", null, null, null, "AI"))));

        assertRequestError(ScopeErrorCode.NO_FUNCTION_ITEMS);
    }

    @Test
    @DisplayName("분석 실행: CR 확인이 실패하면 그 예외를 그대로 던지고 B·G를 조회하지 않는다")
    void requestAnalysisAccessFailure() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(scopeAccessChecker).requireChangeRequest(ACTOR_ID, PROJECT_ID, CHANGE_REQUEST_ID);

        assertThatThrownBy(() -> service.requestAnalysis(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.FORBIDDEN);
        verifyNoInteractions(aiAnalysisFacade, changeRequestFacade);
    }

    private void givenRequestable(String latestStatus) {
        UUID baselineId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewContext(REVIEW_VERSION_ID)).thenReturn(new ReviewContext(REVIEW_VERSION_ID, PROJECT_ID, baselineId, null));
        when(aiAnalysisFacade.getLatestAnalyses(List.of(REVIEW_VERSION_ID), "SCOPE")).thenReturn(Map.of(
                REVIEW_VERSION_ID, new LatestAnalysisView(REVIEW_VERSION_ID, latestStatus, null)));
        when(changeRequestFacade.getReviewItems(REVIEW_VERSION_ID)).thenReturn(new ReviewItemsResponse(REVIEW_VERSION_ID,
                CHANGE_REQUEST_ID, PROJECT_ID, baselineId, List.of(),
                List.of(new ReviewItemsResponse.Item(ITEM_ID, UUID.randomUUID(), "항목", "function", null, null, null, "AI"))));
        when(changeRequestFacade.getReviewQuestions(REVIEW_VERSION_ID)).thenReturn(List.of());
        when(projectFacade.getBaselineSummary(baselineId)).thenReturn(new BaselineSummary(baselineId, null));
    }

    private void assertRequestError(Object expectedCode) {
        assertThatThrownBy(() -> service.requestAnalysis(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expectedCode);
        verify(aiAnalysisFacade, never()).requestScopeAnalysis(any(), any(), any());
    }

    // ===== C-02 분석 이력 =====

    @Test
    @DisplayName("이력: CR의 모든 검토 버전에 걸친 분석을 G 최신순 그대로, 검토 버전 번호와 함께 돌려준다")
    void historyAcrossReviewVersions() {
        UUID oldVersion = UUID.randomUUID();
        UUID latestId = UUID.randomUUID();
        UUID failedId = UUID.randomUUID();
        UUID oldId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of(
                new ReviewVersionView(REVIEW_VERSION_ID, 2, null), new ReviewVersionView(oldVersion, 1, NOW)));
        when(aiAnalysisFacade.getAnalysisHistory(List.of(REVIEW_VERSION_ID, oldVersion), "SCOPE")).thenReturn(List.of(
                summary(latestId, REVIEW_VERSION_ID, "QUEUED"),
                summary(failedId, REVIEW_VERSION_ID, "FAILED"),
                summary(oldId, oldVersion, "COMPLETED")));

        ScopeAnalysisHistoryResponse response = service.findHistory(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID);

        assertThat(response.changeRequestId()).isEqualTo(CHANGE_REQUEST_ID);
        assertThat(response.analyses()).extracting(ScopeAnalysisHistoryResponse.Analysis::aiAnalysisId)
                .containsExactly(latestId, failedId, oldId);
        assertThat(response.analyses()).extracting(ScopeAnalysisHistoryResponse.Analysis::reviewVersionNo)
                .containsExactly(2, 2, 1);
        assertThat(response.analyses()).extracting(ScopeAnalysisHistoryResponse.Analysis::analysisStatus)
                .containsExactly("QUEUED", "FAILED", "COMPLETED");
        assertThat(response.analyses().get(0).requestedBy()).isEqualTo(ACTOR_ID);
    }

    @Test
    @DisplayName("이력: 검토 버전이 없는 CR은 빈 목록, G를 부르지 않는다")
    void historyWithoutReviewVersions() {
        givenCurrentReviewVersion(null);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of());

        assertThat(service.findHistory(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID).analyses()).isEmpty();
        verifyNoInteractions(aiAnalysisFacade);
    }

    @Test
    @DisplayName("이력: CR 확인이 실패하면 그 예외를 그대로 던지고 B·G를 조회하지 않는다")
    void historyAccessFailure() {
        doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다."))
                .when(scopeAccessChecker).requireChangeRequest(ACTOR_ID, PROJECT_ID, CHANGE_REQUEST_ID);

        assertThatThrownBy(() -> service.findHistory(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(aiAnalysisFacade, changeRequestFacade);
    }

    // ===== C-12 분석 결과 비교 =====

    @Test
    @DisplayName("비교: 검토 버전이 바뀐 두 분석을 stableItemKey로 맞춰 추가·삭제·라벨 변화·근거 차이를 보여 준다")
    void compareAcrossReviewVersions() {
        UUID oldVersion = UUID.randomUUID();
        UUID baseId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID keepKey = UUID.randomUUID();
        UUID removedKey = UUID.randomUUID();
        UUID addedKey = UUID.randomUUID();
        UUID sameKey = UUID.randomUUID();
        UUID oldKeep = UUID.randomUUID();
        UUID oldRemoved = UUID.randomUUID();
        UUID oldSame = UUID.randomUUID();
        UUID newKeep = UUID.randomUUID();
        UUID newAdded = UUID.randomUUID();
        UUID newSame = UUID.randomUUID();
        UUID chunkA = UUID.randomUUID();
        UUID chunkB = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenCompletedHistory(oldVersion, targetId, baseId);
        when(aiAnalysisFacade.getAnalysis(baseId)).thenReturn(analysis(baseId, oldVersion, "COMPLETED",
                result(oldKeep, "out_of_scope", oldRemoved, "unclear", oldSame, "in_scope")));
        when(aiAnalysisFacade.getAnalysis(targetId)).thenReturn(analysis(targetId, REVIEW_VERSION_ID, "COMPLETED",
                result(newKeep, "in_scope", newAdded, "out_of_scope", newSame, "in_scope")));
        when(changeRequestFacade.getReviewItemHistory(oldVersion)).thenReturn(items(oldVersion,
                oldKeep, keepKey, oldRemoved, removedKey, oldSame, sameKey));
        when(changeRequestFacade.getReviewItemHistory(REVIEW_VERSION_ID)).thenReturn(items(REVIEW_VERSION_ID,
                newKeep, keepKey, newAdded, addedKey, newSame, sameKey));
        // keep: 근거 chunkA → chunkB, same: 근거 같음(chunkA)
        ItemEvidence baseKeep = aiEvidence(oldKeep, chunkA, baseId);
        ItemEvidence targetKeep = aiEvidence(newKeep, chunkB, targetId);
        when(itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(baseId))
                .thenReturn(List.of(baseKeep, aiEvidence(oldSame, chunkA, baseId)));
        when(itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(targetId))
                .thenReturn(List.of(targetKeep, aiEvidence(newSame, chunkA, targetId)));
        when(projectFacade.getChunks(any())).thenReturn(Map.of(chunkA, chunk(chunkA), chunkB, chunk(chunkB)));

        ScopeAnalysisComparisonResponse response = service.compare(PROJECT_ID, CHANGE_REQUEST_ID, null, null, ACTOR_ID);

        assertThat(response.base().aiAnalysisId()).isEqualTo(baseId);
        assertThat(response.target().aiAnalysisId()).isEqualTo(targetId);
        // target 순서, 그 뒤에 base에만 있는 항목
        assertThat(response.items()).extracting(ScopeAnalysisComparisonResponse.Item::stableItemKey)
                .containsExactly(keepKey, addedKey, sameKey, removedKey);
        assertThat(response.items()).extracting(ScopeAnalysisComparisonResponse.Item::change)
                .containsExactly(Change.LABEL_CHANGED, Change.ADDED, Change.UNCHANGED, Change.REMOVED);
        ScopeAnalysisComparisonResponse.Item keep = response.items().get(0);
        assertThat(keep.base()).isEqualTo(new ScopeAnalysisComparisonResponse.Side(oldKeep, AiScopeLabel.OUT_OF_SCOPE));
        assertThat(keep.target()).isEqualTo(new ScopeAnalysisComparisonResponse.Side(newKeep, AiScopeLabel.IN_SCOPE));
        assertThat(keep.addedEvidences()).extracting(ScopeAnalysisComparisonResponse.Evidence::itemEvidenceId)
                .containsExactly(targetKeep.getItemEvidenceId());
        assertThat(keep.removedEvidences()).extracting(ScopeAnalysisComparisonResponse.Evidence::itemEvidenceId)
                .containsExactly(baseKeep.getItemEvidenceId());
        assertThat(keep.addedEvidences().get(0).source().documentChunkId()).isEqualTo(chunkB);
        assertThat(response.items().get(1).base()).isNull();
        assertThat(response.items().get(3).target()).isNull();
        assertThat(response.items().get(2).addedEvidences()).isEmpty();
    }

    @Test
    @DisplayName("비교: 라벨이 같고 근거만 다르면 EVIDENCE_CHANGED")
    void compareEvidenceOnly() {
        UUID baseId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        givenCompletedHistory(null, targetId, baseId);
        when(aiAnalysisFacade.getAnalysis(baseId)).thenReturn(analysis(baseId, REVIEW_VERSION_ID, "COMPLETED", result(ITEM_ID, "out_of_scope")));
        when(aiAnalysisFacade.getAnalysis(targetId)).thenReturn(analysis(targetId, REVIEW_VERSION_ID, "COMPLETED", result(ITEM_ID, "out_of_scope")));
        when(changeRequestFacade.getReviewItemHistory(REVIEW_VERSION_ID)).thenReturn(items(REVIEW_VERSION_ID, ITEM_ID, UUID.randomUUID()));
        when(itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(baseId)).thenReturn(List.of());
        when(itemEvidenceRepository.findByAiAnalysisIdOrderByCreatedAtAscItemEvidenceIdAsc(targetId))
                .thenReturn(List.of(aiEvidence(ITEM_ID, UUID.randomUUID(), targetId)));
        when(projectFacade.getChunks(any())).thenReturn(Map.of());

        ScopeAnalysisComparisonResponse.Item item = service.compare(PROJECT_ID, CHANGE_REQUEST_ID, null, null, ACTOR_ID).items().get(0);

        assertThat(item.change()).isEqualTo(Change.EVIDENCE_CHANGED);
        assertThat(item.addedEvidences()).hasSize(1);
        assertThat(item.addedEvidences().get(0).source()).isNull();
    }

    @Test
    @DisplayName("비교: 완료된 분석이 하나뿐이면 target만, 항목은 비어 있다 (진행 중·실패 분석은 제외)")
    void compareWithOneCompleted() {
        UUID targetId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null)));
        when(aiAnalysisFacade.getAnalysisHistory(List.of(REVIEW_VERSION_ID), "SCOPE")).thenReturn(List.of(
                summary(UUID.randomUUID(), REVIEW_VERSION_ID, "QUEUED"),
                summary(targetId, REVIEW_VERSION_ID, "COMPLETED"),
                summary(UUID.randomUUID(), REVIEW_VERSION_ID, "FAILED")));
        when(aiAnalysisFacade.getAnalysis(targetId)).thenReturn(analysis(targetId, REVIEW_VERSION_ID, "COMPLETED", result(ITEM_ID, "in_scope")));

        ScopeAnalysisComparisonResponse response = service.compare(PROJECT_ID, CHANGE_REQUEST_ID, null, null, ACTOR_ID);

        assertThat(response.base()).isNull();
        assertThat(response.target().aiAnalysisId()).isEqualTo(targetId);
        assertThat(response.items()).isEmpty();
    }

    @Test
    @DisplayName("비교: 완료된 분석이 없으면 base·target 모두 null")
    void compareWithoutCompleted() {
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of());

        ScopeAnalysisComparisonResponse response = service.compare(PROJECT_ID, CHANGE_REQUEST_ID, null, null, ACTOR_ID);

        assertThat(response.base()).isNull();
        assertThat(response.target()).isNull();
        assertThat(response.items()).isEmpty();
        verifyNoInteractions(aiAnalysisFacade);
    }

    @Test
    @DisplayName("비교: 두 분석을 지정하면 그 둘을 비교한다")
    void compareSpecified() {
        UUID baseId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null)));
        when(aiAnalysisFacade.getAnalysis(baseId)).thenReturn(analysis(baseId, REVIEW_VERSION_ID, "COMPLETED", result(ITEM_ID, "unclear")));
        when(aiAnalysisFacade.getAnalysis(targetId)).thenReturn(analysis(targetId, REVIEW_VERSION_ID, "COMPLETED", result(ITEM_ID, "in_scope")));
        when(changeRequestFacade.getReviewItemHistory(REVIEW_VERSION_ID)).thenReturn(items(REVIEW_VERSION_ID, ITEM_ID, UUID.randomUUID()));

        ScopeAnalysisComparisonResponse response = service.compare(PROJECT_ID, CHANGE_REQUEST_ID, baseId, targetId, ACTOR_ID);

        assertThat(response.items()).extracting(ScopeAnalysisComparisonResponse.Item::change).containsExactly(Change.LABEL_CHANGED);
        verify(aiAnalysisFacade, never()).getAnalysisHistory(any(), any());
    }

    @Test
    @DisplayName("비교: 지정한 분석이 완료되지 않았으면 409 SCOPE_ANALYSIS_NOT_COMPLETED")
    void compareNotCompletedReturns409() {
        UUID baseId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null)));
        when(aiAnalysisFacade.getAnalysis(baseId)).thenReturn(analysis(baseId, REVIEW_VERSION_ID, "FAILED", null));

        assertThatThrownBy(() -> service.compare(PROJECT_ID, CHANGE_REQUEST_ID, baseId, targetId, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.ANALYSIS_NOT_COMPLETED);
    }

    @Test
    @DisplayName("비교: 지정한 분석이 다른 CR의 분석이면 없는 분석과 같은 404")
    void compareOtherChangeRequestAnalysisReturns404() {
        UUID baseId = UUID.randomUUID();
        givenCurrentReviewVersion(REVIEW_VERSION_ID);
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null)));
        when(aiAnalysisFacade.getAnalysis(baseId)).thenReturn(analysis(baseId, UUID.randomUUID(), "COMPLETED", result(ITEM_ID, "in_scope")));

        assertNotFound(() -> service.compare(PROJECT_ID, CHANGE_REQUEST_ID, baseId, UUID.randomUUID(), ACTOR_ID));
    }

    @Test
    @DisplayName("비교: 분석을 하나만 지정하거나 같은 분석을 두 번 지정하면 400, CR을 조회하지 않는다")
    void compareInvalidParamsReturn400() {
        UUID id = UUID.randomUUID();
        for (UUID[] pair : new UUID[][]{{id, null}, {null, id}, {id, id}}) {
            assertThatThrownBy(() -> service.compare(PROJECT_ID, CHANGE_REQUEST_ID, pair[0], pair[1], ACTOR_ID))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(GlobalErrorCode.INVALID_INPUT);
        }
        verifyNoInteractions(scopeAccessChecker, aiAnalysisFacade);
    }

    // 검토 버전이 하나(현재)거나 둘(이전 + 현재)인 CR의 완료 분석 이력 (최신순)
    private void givenCompletedHistory(UUID oldVersion, UUID latestId, UUID previousId) {
        List<ReviewVersionView> versions = oldVersion == null
                ? List.of(new ReviewVersionView(REVIEW_VERSION_ID, 1, null))
                : List.of(new ReviewVersionView(REVIEW_VERSION_ID, 2, null), new ReviewVersionView(oldVersion, 1, NOW));
        when(changeRequestFacade.getReviewVersions(CHANGE_REQUEST_ID)).thenReturn(versions);
        when(aiAnalysisFacade.getAnalysisHistory(versions.stream().map(ReviewVersionView::reviewVersionId).toList(), "SCOPE"))
                .thenReturn(List.of(
                        summary(latestId, REVIEW_VERSION_ID, "COMPLETED"),
                        summary(previousId, oldVersion == null ? REVIEW_VERSION_ID : oldVersion, "COMPLETED")));
    }

    private AiAnalysisSummary summary(UUID id, UUID reviewVersionId, String status) {
        return new AiAnalysisSummary(id, reviewVersionId, "SCOPE", status, ACTOR_ID, NOW, null);
    }

    // (요청 항목 ID, stableItemKey) 쌍
    private ReviewItemsResponse items(UUID reviewVersionId, UUID... itemAndKey) {
        List<ReviewItemsResponse.Item> items = new ArrayList<>();
        for (int i = 0; i < itemAndKey.length; i += 2) {
            items.add(new ReviewItemsResponse.Item(itemAndKey[i], itemAndKey[i + 1], "항목", "function", null, null, null, "AI"));
        }
        return new ReviewItemsResponse(reviewVersionId, CHANGE_REQUEST_ID, PROJECT_ID, UUID.randomUUID(), List.of(), items);
    }

    // (항목 ID, 라벨) 쌍으로 최소 AI 결과 JSON
    private ObjectNode result(Object... itemAndLabel) {
        ObjectNode result = objectMapper.createObjectNode();
        result.putObject("meta").put("schema_version", "0.3.0");
        result.put("status", "READY_FOR_REVIEW");
        ArrayNode assessments = result.putArray("assessments");
        for (int i = 0; i < itemAndLabel.length; i += 2) {
            ObjectNode assessment = assessments.addObject();
            assessment.put("item_id", itemAndLabel[i].toString());
            assessment.put("label", (String) itemAndLabel[i + 1]);
            assessment.putArray("evidence");
        }
        return result;
    }

    private ItemEvidence aiEvidence(UUID itemId, UUID chunkId, UUID analysisId) {
        ItemEvidence evidence = ItemEvidence.createAi(itemId, chunkId, analysisId, "인용문", true, NOW);
        ReflectionTestUtils.setField(evidence, "itemEvidenceId", UUID.randomUUID());
        return evidence;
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
