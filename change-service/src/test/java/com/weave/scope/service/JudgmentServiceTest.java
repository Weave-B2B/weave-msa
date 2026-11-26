package com.weave.scope.service;

import com.weave.changerequest.dto.ReviewItemsResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.CreateJudgmentRequest;
import com.weave.scope.dto.JudgmentHistoryResponse;
import com.weave.scope.dto.JudgmentResponse;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.JudgmentEvidence;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import com.weave.scope.repository.JudgmentEvidenceRepository;
import com.weave.scope.repository.PmJudgmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyCollection;

@ExtendWith(MockitoExtension.class)
class JudgmentServiceTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID REQUEST_ITEM_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();

    @Mock
    private PmJudgmentRepository pmJudgmentRepository;

    @Mock
    private JudgmentEvidenceRepository judgmentEvidenceRepository;

    @Mock
    private ItemEvidenceRepository itemEvidenceRepository;

    @Mock
    private ChangeRequestFacade changeRequestFacade;

    @Mock
    private ScopeAccessChecker scopeAccessChecker;

    @Mock
    private ScopeAuditRecorder scopeAuditRecorder;

    @Mock
    private AiAnalysisFacade aiAnalysisFacade;

    @Spy
    private ScopeAnalysisResultReader resultReader = new ScopeAnalysisResultReader();

    @InjectMocks
    private JudgmentService judgmentService;

    private final UUID savedJudgmentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        // Repository가 Mock이라 save가 ID를 만들지 않는다 → 실제 저장처럼 ID를 채워 같은 객체를 돌려준다
        lenient().when(pmJudgmentRepository.save(any(PmJudgment.class))).thenAnswer(invocation -> {
            PmJudgment judgment = invocation.getArgument(0);
            ReflectionTestUtils.setField(judgment, "pmJudgmentId", savedJudgmentId);
            return judgment;
        });
    }

    @Test
    @DisplayName("근거 없이 판단을 저장한다")
    void createWithoutEvidence() {
        CreateJudgmentRequest request = new CreateJudgmentRequest(ScopeStatus.UNCLEAR, "고객 확인 필요", null);

        JudgmentResponse response = judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID, request);

        ArgumentCaptor<PmJudgment> saved = ArgumentCaptor.forClass(PmJudgment.class);
        verify(pmJudgmentRepository).save(saved.capture());
        assertThat(saved.getValue().getRequestItemId()).isEqualTo(REQUEST_ITEM_ID);
        assertThat(saved.getValue().getCompanyMemberId()).isEqualTo(ACTOR_ID);
        assertThat(saved.getValue().getScopeStatus()).isEqualTo(ScopeStatus.UNCLEAR);
        assertThat(saved.getValue().getJudgedAt()).isNotNull();

        verify(itemEvidenceRepository, never()).findAllById(any());
        assertThat(response.pmJudgmentId()).isEqualTo(savedJudgmentId);
        assertThat(response.judgedBy()).isEqualTo(ACTOR_ID);
        assertThat(response.evidenceIds()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("선택한 근거마다 판단-근거 연결을 저장한다")
    void createLinksEachSelectedEvidence() {
        ItemEvidence first = evidence(REQUEST_ITEM_ID, null);
        ItemEvidence second = evidence(REQUEST_ITEM_ID, null);
        List<UUID> evidenceIds = List.of(first.getItemEvidenceId(), second.getItemEvidenceId());
        when(itemEvidenceRepository.findAllById(evidenceIds)).thenReturn(List.of(first, second));

        JudgmentResponse response = judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateJudgmentRequest(ScopeStatus.OUT_OF_SCOPE, "기능명세 F-11 제외", evidenceIds));

        ArgumentCaptor<List<JudgmentEvidence>> links = ArgumentCaptor.forClass(List.class);
        verify(judgmentEvidenceRepository).saveAll(links.capture());
        assertThat(links.getValue()).hasSize(2);
        assertThat(links.getValue()).allSatisfy(link -> assertThat(link.getPmJudgment().getPmJudgmentId()).isEqualTo(savedJudgmentId));
        assertThat(links.getValue()).extracting(JudgmentEvidence::getItemEvidence).containsExactly(first, second);
        assertThat(response.evidenceIds()).containsExactlyElementsOf(evidenceIds);
    }

    @Test
    @DisplayName("같은 근거를 두 번 보내면 400")
    void duplicateEvidenceIdsReturns400() {
        UUID evidenceId = UUID.randomUUID();

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, List.of(evidenceId, evidenceId)),
                ScopeErrorCode.EVIDENCE_IDS_DUPLICATED);
    }

    @Test
    @DisplayName("없는 근거가 있으면 404")
    void missingEvidenceReturns404() {
        ItemEvidence found = evidence(REQUEST_ITEM_ID, null);
        List<UUID> evidenceIds = List.of(found.getItemEvidenceId(), UUID.randomUUID());
        when(itemEvidenceRepository.findAllById(evidenceIds)).thenReturn(List.of(found));

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, evidenceIds),
                ScopeErrorCode.EVIDENCE_NOT_FOUND);
    }

    @Test
    @DisplayName("다른 요청 항목의 근거가 있으면 400")
    void evidenceOfOtherItemReturns400() {
        ItemEvidence other = evidence(UUID.randomUUID(), null);
        List<UUID> evidenceIds = List.of(other.getItemEvidenceId());
        when(itemEvidenceRepository.findAllById(evidenceIds)).thenReturn(List.of(other));

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, evidenceIds),
                ScopeErrorCode.EVIDENCE_ITEM_MISMATCH);
    }

    @Test
    @DisplayName("제외된 근거가 있으면 409")
    void excludedEvidenceReturns409() {
        ItemEvidence excluded = evidence(REQUEST_ITEM_ID, OffsetDateTime.now());
        List<UUID> evidenceIds = List.of(excluded.getItemEvidenceId());
        when(itemEvidenceRepository.findAllById(evidenceIds)).thenReturn(List.of(excluded));

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, evidenceIds),
                ScopeErrorCode.EVIDENCE_EXCLUDED);
    }

    @Test
    @DisplayName("판단 저장 전에 권한·항목·동결을 변경용으로 확인한다")
    void createChecksEditableItemFirst() {
        judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, null));

        verify(scopeAccessChecker).requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID);
    }

    @Test
    @DisplayName("동결된 검토 버전이면 409, 근거 조회·저장을 하지 않는다")
    void createOnFrozenReviewVersionReturns409() {
        when(scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.REVIEW_VERSION_FROZEN));

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, List.of(UUID.randomUUID())),
                ScopeErrorCode.REVIEW_VERSION_FROZEN);
        verify(itemEvidenceRepository, never()).findAllById(any());
    }

    @Test
    @DisplayName("제외된 요청 항목이면 409, 근거 조회·저장을 하지 않는다")
    void createOnRetiredItemReturns409() {
        when(scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.REQUEST_ITEM_RETIRED));

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, List.of(UUID.randomUUID())),
                ScopeErrorCode.REQUEST_ITEM_RETIRED);
        verify(itemEvidenceRepository, never()).findAllById(any());
        verify(pmJudgmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("권한이 없거나 항목이 없으면 확인 예외를 그대로 던지고 저장하지 않는다")
    void createWithoutAccessPropagatesError() {
        when(scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(GlobalErrorCode.FORBIDDEN));

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, null), GlobalErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("이력 조회는 조회용 확인만 한다 (동결된 검토 버전도 조회 가능)")
    void historyChecksItemWithoutFrozen() {
        when(pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(REQUEST_ITEM_ID)).thenReturn(List.of());

        judgmentService.findHistory(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID);

        verify(scopeAccessChecker).requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID);
        verify(scopeAccessChecker, never()).requireEditableItem(any(), any(), any());
    }

    @Test
    @DisplayName("이력 조회에서 다른 프로젝트 항목이면 404, 판단을 조회하지 않는다")
    void historyOfOtherProjectItemReturns404() {
        when(scopeAccessChecker.requireItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "요청 항목을 찾을 수 없습니다."));

        assertThatThrownBy(() -> judgmentService.findHistory(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.NOT_FOUND);
        verify(pmJudgmentRepository, never()).findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(any());
    }

    @Test
    @DisplayName("판단을 저장하면 직전 판단과 새 판단으로 감사 기록을 남긴다")
    void createRecordsAuditWithPreviousJudgment() {
        PmJudgment previous = judgment(REQUEST_ITEM_ID, ScopeStatus.UNCLEAR, OffsetDateTime.now().minusDays(1));
        when(pmJudgmentRepository.findLatestByRequestItemIds(List.of(REQUEST_ITEM_ID))).thenReturn(List.of(previous));

        judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, "범위 내", null));

        ArgumentCaptor<PmJudgment> saved = ArgumentCaptor.forClass(PmJudgment.class);
        verify(scopeAuditRecorder).recordJudgment(eq(PROJECT_ID), eq(ACTOR_ID), eq(previous), saved.capture(), eq(List.of()));
        assertThat(saved.getValue().getPmJudgmentId()).isEqualTo(savedJudgmentId);
        assertThat(saved.getValue().getScopeStatus()).isEqualTo(ScopeStatus.IN_SCOPE);
    }

    @Test
    @DisplayName("첫 판단이면 감사 기록의 직전 판단은 null")
    void createFirstJudgmentRecordsAuditWithoutPrevious() {
        judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, null));

        verify(scopeAuditRecorder).recordJudgment(eq(PROJECT_ID), eq(ACTOR_ID), isNull(), any(PmJudgment.class), eq(List.of()));
    }

    @Test
    @DisplayName("감사 기록이 실패하면 예외를 그대로 던진다 (트랜잭션이 저장도 취소)")
    void createPropagatesAuditFailure() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(scopeAuditRecorder).recordJudgment(any(), any(), any(), any(), any());

        assertThatThrownBy(() -> judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, null)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("검증에 실패하면 감사 기록을 남기지 않는다")
    void createValidationFailureSkipsAudit() {
        UUID evidenceId = UUID.randomUUID();

        assertError(new CreateJudgmentRequest(ScopeStatus.IN_SCOPE, null, List.of(evidenceId, evidenceId)),
                ScopeErrorCode.EVIDENCE_IDS_DUPLICATED);
        verify(scopeAuditRecorder, never()).recordJudgment(any(), any(), any(), any(), any());
    }

    private void assertError(CreateJudgmentRequest request, Object expectedCode) {
        assertThatThrownBy(() -> judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expectedCode);

        // 검증에 실패하면 아무것도 저장하지 않는다
        verify(pmJudgmentRepository, never()).save(any());
        verify(judgmentEvidenceRepository, never()).saveAll(anyList());
    }

    // DB 없이 만든 근거라 ID는 직접 채운다. excludedAt이 있으면 제외된 근거로 만든다
    private ItemEvidence evidence(UUID requestItemId, OffsetDateTime excludedAt) {
        ItemEvidence evidence = ItemEvidence.createManual(requestItemId, UUID.randomUUID(), "인용문", null, false,
                ACTOR_ID, OffsetDateTime.now());
        ReflectionTestUtils.setField(evidence, "itemEvidenceId", UUID.randomUUID());
        if (excludedAt != null) {
            evidence.exclude("제외 사유", ACTOR_ID, excludedAt);
        }
        return evidence;
    }

    @Test
    @DisplayName("판단이 없으면 빈 이력을 돌려주고 근거는 조회하지 않는다")
    void historyIsEmptyWithoutJudgments() {
        when(pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(REQUEST_ITEM_ID)).thenReturn(List.of());

        JudgmentHistoryResponse response = judgmentService.findHistory(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID);

        assertThat(response.requestItemId()).isEqualTo(REQUEST_ITEM_ID);
        assertThat(response.judgments()).isEmpty();
        verify(judgmentEvidenceRepository, never()).findAllWithEvidenceByPmJudgmentIds(anyCollection());
    }

    @Test
    @DisplayName("이력은 최신순이고 판단 번호는 가장 오래된 판단이 1이다")
    void historyNumbersVersionsFromOldest() {
        OffsetDateTime now = OffsetDateTime.now();
        PmJudgment latest = judgment(ScopeStatus.OUT_OF_SCOPE, now);
        PmJudgment middle = judgment(ScopeStatus.UNCLEAR, now.minusDays(1));
        PmJudgment oldest = judgment(ScopeStatus.IN_SCOPE, now.minusDays(2));
        when(pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(REQUEST_ITEM_ID))
                .thenReturn(List.of(latest, middle, oldest));
        when(judgmentEvidenceRepository.findAllWithEvidenceByPmJudgmentIds(anyCollection())).thenReturn(List.of());

        JudgmentHistoryResponse response = judgmentService.findHistory(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID);

        assertThat(response.judgments()).extracting(JudgmentHistoryResponse.Judgment::pmJudgmentId)
                .containsExactly(latest.getPmJudgmentId(), middle.getPmJudgmentId(), oldest.getPmJudgmentId());
        assertThat(response.judgments()).extracting(JudgmentHistoryResponse.Judgment::version)
                .containsExactly(3, 2, 1);
        assertThat(response.judgments().get(0).judgedBy()).isEqualTo(ACTOR_ID);
        assertThat(response.judgments()).allSatisfy(j -> assertThat(j.evidences()).isEmpty());
    }

    @Test
    @DisplayName("판단마다 당시 선택한 근거를 붙이고, 이후 제외된 근거는 excluded로 표시한다")
    void historyAttachesEvidencesPerJudgment() {
        OffsetDateTime now = OffsetDateTime.now();
        PmJudgment latest = judgment(ScopeStatus.OUT_OF_SCOPE, now);
        PmJudgment older = judgment(ScopeStatus.UNCLEAR, now.minusDays(1));
        ItemEvidence active = evidence(REQUEST_ITEM_ID, null);
        ItemEvidence excludedLater = evidence(REQUEST_ITEM_ID, now);
        when(pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(REQUEST_ITEM_ID))
                .thenReturn(List.of(latest, older));
        when(judgmentEvidenceRepository.findAllWithEvidenceByPmJudgmentIds(anyCollection())).thenReturn(List.of(
                JudgmentEvidence.create(latest, active),
                JudgmentEvidence.create(older, excludedLater),
                JudgmentEvidence.create(older, active)));

        JudgmentHistoryResponse response = judgmentService.findHistory(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID);

        JudgmentHistoryResponse.Judgment first = response.judgments().get(0);
        JudgmentHistoryResponse.Judgment second = response.judgments().get(1);
        assertThat(first.evidences()).extracting(JudgmentHistoryResponse.Evidence::itemEvidenceId)
                .containsExactly(active.getItemEvidenceId());
        assertThat(second.evidences()).extracting(JudgmentHistoryResponse.Evidence::itemEvidenceId)
                .containsExactly(excludedLater.getItemEvidenceId(), active.getItemEvidenceId());
        assertThat(second.evidences()).extracting(JudgmentHistoryResponse.Evidence::excluded)
                .containsExactly(true, false);
        // 제외된 근거는 누가·언제·왜 뺐는지 함께, 제외 안 된 근거는 null
        assertThat(second.evidences().get(0).excludedAt()).isEqualTo(excludedLater.getExcludedAt());
        assertThat(second.evidences().get(0).excludedBy()).isEqualTo(ACTOR_ID);
        assertThat(second.evidences().get(0).exclusionReason()).isEqualTo("제외 사유");
        assertThat(second.evidences().get(1).excludedAt()).isNull();
        assertThat(second.evidences().get(1).excludedBy()).isNull();
        assertThat(second.evidences().get(1).exclusionReason()).isNull();
    }

    @Test
    @DisplayName("확정 판단 조회: B 항목 순서대로 항목마다 최근 판단을 주고, 판단 없는 항목은 판단 값이 null")
    void confirmedJudgmentsPerItem() {
        UUID reviewVersionId = UUID.randomUUID();
        ReviewItemsResponse.Item judged = reviewItem();
        ReviewItemsResponse.Item unjudged = reviewItem();
        when(changeRequestFacade.getReviewItems(reviewVersionId)).thenReturn(reviewItems(reviewVersionId, judged, unjudged));
        PmJudgment latest = judgment(judged.requestItemId(), ScopeStatus.OUT_OF_SCOPE, OffsetDateTime.now());
        when(pmJudgmentRepository.findLatestByRequestItemIds(List.of(judged.requestItemId(), unjudged.requestItemId())))
                .thenReturn(List.of(latest));

        List<ConfirmedJudgmentView> views = judgmentService.getConfirmedJudgments(reviewVersionId);

        assertThat(views).containsExactly(
                new ConfirmedJudgmentView(judged.requestItemId(), judged.stableItemKey(), latest.getPmJudgmentId(),
                        ScopeStatus.OUT_OF_SCOPE, "사유", null, latest.getJudgedAt()),
                new ConfirmedJudgmentView(unjudged.requestItemId(), unjudged.stableItemKey(),
                        null, null, null, null, null));
    }

    @Test
    @DisplayName("확정 판단 조회: 최근 완료 범위 분석에서 approved_change 항목의 변경합의서 참조를 넣는다")
    void confirmedJudgmentsFillApprovedChangeRef() {
        UUID reviewVersionId = UUID.randomUUID();
        ReviewItemsResponse.Item approved = reviewItem();
        ReviewItemsResponse.Item outOfScope = reviewItem();
        when(changeRequestFacade.getReviewItems(reviewVersionId)).thenReturn(reviewItems(reviewVersionId, approved, outOfScope));
        PmJudgment latest = judgment(approved.requestItemId(), ScopeStatus.IN_SCOPE, OffsetDateTime.now());
        when(pmJudgmentRepository.findLatestByRequestItemIds(List.of(approved.requestItemId(), outOfScope.requestItemId())))
                .thenReturn(List.of(latest));
        String agreementId = UUID.randomUUID().toString();
        ObjectNode result = new ObjectMapper().createObjectNode();
        result.putObject("meta").put("schema_version", "0.3.0");
        ObjectNode a1 = result.putArray("assessments").addObject();
        a1.put("item_id", approved.requestItemId().toString());
        a1.put("label", "approved_change");
        a1.put("approved_change_ref", agreementId);
        // approved_change가 아닌 항목의 참조는 넣지 않는다
        ObjectNode a2 = ((ArrayNode) result.path("assessments")).addObject();
        a2.put("item_id", outOfScope.requestItemId().toString());
        a2.put("label", "out_of_scope");
        a2.put("approved_change_ref", "잘못 들어온 값");
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of(reviewVersionId,
                new LatestAnalysisView(reviewVersionId, "QUEUED", new AiAnalysisView(UUID.randomUUID(), reviewVersionId,
                        "SCOPE", "COMPLETED", null, result, null, false, ACTOR_ID, OffsetDateTime.now(), OffsetDateTime.now()))));

        List<ConfirmedJudgmentView> views = judgmentService.getConfirmedJudgments(reviewVersionId);

        assertThat(views).extracting(ConfirmedJudgmentView::approvedChangeRef).containsExactly(agreementId, null);
        assertThat(views.get(0).pmJudgmentId()).isEqualTo(latest.getPmJudgmentId());
    }

    @Test
    @DisplayName("확정 판단 조회: 완료된 범위 분석이 없으면 변경합의서 참조는 null")
    void confirmedJudgmentsWithoutCompletedAnalysis() {
        UUID reviewVersionId = UUID.randomUUID();
        ReviewItemsResponse.Item item = reviewItem();
        when(changeRequestFacade.getReviewItems(reviewVersionId)).thenReturn(reviewItems(reviewVersionId, item));
        when(pmJudgmentRepository.findLatestByRequestItemIds(List.of(item.requestItemId()))).thenReturn(List.of());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), "SCOPE")).thenReturn(Map.of(
                reviewVersionId, new LatestAnalysisView(reviewVersionId, "QUEUED", null)));

        assertThat(judgmentService.getConfirmedJudgments(reviewVersionId))
                .extracting(ConfirmedJudgmentView::approvedChangeRef).containsExactly((String) null);
    }

    @Test
    @DisplayName("확정 판단 조회: 항목이 없는 검토 버전은 빈 목록, 판단은 조회하지 않는다")
    void confirmedJudgmentsWithoutItems() {
        UUID reviewVersionId = UUID.randomUUID();
        when(changeRequestFacade.getReviewItems(reviewVersionId)).thenReturn(reviewItems(reviewVersionId));

        assertThat(judgmentService.getConfirmedJudgments(reviewVersionId)).isEmpty();
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
    }

    @Test
    @DisplayName("확정 판단 조회: 검토 버전 ID가 null이면 IllegalArgumentException, B를 호출하지 않는다")
    void confirmedJudgmentsRejectsNullReviewVersion() {
        assertThatThrownBy(() -> judgmentService.getConfirmedJudgments(null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(changeRequestFacade, never()).getReviewItems(any());
    }

    @Test
    @DisplayName("확정 판단 조회: 없는 검토 버전이면 B의 404 예외를 그대로 던진다")
    void confirmedJudgmentsPropagatesMissingReviewVersion() {
        UUID reviewVersionId = UUID.randomUUID();
        when(changeRequestFacade.getReviewItems(reviewVersionId))
                .thenThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "검토 버전을 찾을 수 없습니다."));

        assertThatThrownBy(() -> judgmentService.getConfirmedJudgments(reviewVersionId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.NOT_FOUND);
        verify(pmJudgmentRepository, never()).findLatestByRequestItemIds(anyCollection());
    }

    private ReviewItemsResponse.Item reviewItem() {
        return new ReviewItemsResponse.Item(
                UUID.randomUUID(), UUID.randomUUID(), "항목 내용", null, null, null, null, null);
    }

    private ReviewItemsResponse reviewItems(UUID reviewVersionId, ReviewItemsResponse.Item... items) {
        return new ReviewItemsResponse(
                reviewVersionId, UUID.randomUUID(), PROJECT_ID, UUID.randomUUID(), List.of(), List.of(items));
    }

    private PmJudgment judgment(UUID requestItemId, ScopeStatus status, OffsetDateTime judgedAt) {
        PmJudgment judgment = PmJudgment.create(requestItemId, ACTOR_ID, status, "사유", judgedAt);
        ReflectionTestUtils.setField(judgment, "pmJudgmentId", UUID.randomUUID());
        return judgment;
    }

    // DB 없이 만든 판단이라 ID는 직접 채운다
    private PmJudgment judgment(ScopeStatus status, OffsetDateTime judgedAt) {
        PmJudgment judgment = PmJudgment.create(REQUEST_ITEM_ID, ACTOR_ID, status, "사유", judgedAt);
        ReflectionTestUtils.setField(judgment, "pmJudgmentId", UUID.randomUUID());
        return judgment;
    }
}
