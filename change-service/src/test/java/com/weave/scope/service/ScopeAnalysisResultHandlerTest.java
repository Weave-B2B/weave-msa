package com.weave.scope.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.integration.ScopeProjectGateway.ChunkView;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.enums.EvidenceOrigin;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScopeAnalysisResultHandlerTest {

    private static final UUID ANALYSIS_ID = UUID.randomUUID();
    private static final UUID REVIEW_VERSION_ID = UUID.randomUUID();
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID BASELINE_ID = UUID.randomUUID();
    private static final UUID DOC_VERSION_ID = UUID.randomUUID();
    private static final UUID ITEM_A = UUID.randomUUID();
    private static final UUID ITEM_B = UUID.randomUUID();
    private static final UUID KEY_A = UUID.randomUUID();
    private static final UUID CHUNK_1 = UUID.randomUUID();
    private static final UUID CHUNK_2 = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-02T06:00:00Z");

    @Mock
    private AiAnalysisFacade aiAnalysisFacade;
    @Mock
    private ChangeRequestFacade changeRequestFacade;
    @Mock
    private ScopeProjectGateway projectFacade;
    @Mock
    private AgreementFacade agreementFacade;
    @Mock
    private ItemEvidenceRepository itemEvidenceRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<UUID, ChunkView> chunks = new HashMap<>();
    private ScopeAnalysisResultHandler handler;

    @BeforeEach
    void setUp() {
        ObjectProvider<AiAnalysisFacade> aiAnalysisFacadeProvider = mock();
        lenient().when(aiAnalysisFacadeProvider.getObject()).thenReturn(aiAnalysisFacade);
        handler = new ScopeAnalysisResultHandler(new ScopeAnalysisResultReader(), aiAnalysisFacadeProvider, changeRequestFacade,
                projectFacade, agreementFacade, itemEvidenceRepository, Clock.fixed(NOW, ZoneOffset.UTC));
        lenient().when(changeRequestFacade.getReviewContext(REVIEW_VERSION_ID))
                .thenReturn(new ReviewContext(REVIEW_VERSION_ID, PROJECT_ID, BASELINE_ID, null));
        lenient().when(changeRequestFacade.getReviewItemHistory(REVIEW_VERSION_ID)).thenReturn(new ReviewItemsResponse(
                REVIEW_VERSION_ID, UUID.randomUUID(), PROJECT_ID, BASELINE_ID, List.of(), List.of(
                new ReviewItemsResponse.Item(ITEM_A, KEY_A, "항목 A", "function", null, null, null, "AI"),
                new ReviewItemsResponse.Item(ITEM_B, UUID.randomUUID(), "항목 B", "function", null, null, null, "AI"))));
        givenRequested(ITEM_A, ITEM_B);
    }

    @Test
    @DisplayName("결과 처리기 분석 유형은 SCOPE")
    void analysisTypeIsScope() {
        assertThat(handler.analysisType()).isEqualTo("SCOPE");
    }

    @Test
    @DisplayName("locator가 chunk:<청크 ID>면 조항·페이지 대신 그 청크로 저장한다 (기준선 밖·없는 청크는 저장 안 함)")
    void savesEvidenceByChunkLocator() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "out_of_scope");
        // 조항·페이지가 틀려도 locator의 청크를 쓴다
        evidence(a, "WRONG", 99, "간편결제는 제외한다.").put("locator", "chunk:" + CHUNK_1);
        evidence(a, "WRONG", 99, "없는 청크").put("locator", "chunk:" + UUID.randomUUID());
        // 형식이 틀린 locator는 기존 방식(문서 버전·조항·페이지)으로 찾는다 — 여기선 못 찾아 저장 안 함
        evidence(a, "X-98", 98, "형식이 틀린 locator").put("locator", "chunk:not-a-uuid");
        ObjectNode b = assessment(output, ITEM_B, "unclear");
        b.putArray("missing_info").add("download_scope");
        givenChunk("F-07", 3, CHUNK_1, "결제 수단은 신용카드만. 간편결제는 제외한다.", Set.of(BASELINE_ID));

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output);

        List<ItemEvidence> saved = savedEvidences();
        assertThat(saved).extracting(ItemEvidence::getDocumentChunkId).containsExactly(CHUNK_1);
        assertThat(saved).extracting(ItemEvidence::getLocationVerified).containsExactly(true);
        verify(projectFacade, never()).findChunk(DOC_VERSION_ID, "WRONG", 99);
        verify(projectFacade).findChunk(DOC_VERSION_ID, "X-98", 98);
    }

    @Test
    @DisplayName("근거마다 청크를 찾아 AI 근거로 저장한다 (출처 AI, 분석 ID, 인용 위치 확인, 작성자 없음)")
    void savesEvidences() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "out_of_scope");
        evidence(a, "F-07", 3, "간편결제는 제외한다.");
        evidence(a, "F-12", 4, "청크에 없는 문장");
        ObjectNode b = assessment(output, ITEM_B, "unclear");
        b.putArray("missing_info").add("download_scope");
        givenChunk("F-07", 3, CHUNK_1, "결제 수단은 신용카드만. 간편결제는 제외한다.", Set.of(BASELINE_ID));
        givenChunk("F-12", 4, CHUNK_2, "주문 목록은 조회만 제공한다.", Set.of(BASELINE_ID));

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output);

        List<ItemEvidence> saved = savedEvidences();
        assertThat(saved).hasSize(2);
        assertThat(saved).allSatisfy(e -> {
            assertThat(e.getRequestItemId()).isEqualTo(ITEM_A);
            assertThat(e.getAiAnalysisId()).isEqualTo(ANALYSIS_ID);
            assertThat(e.getEvidenceOrigin()).isEqualTo(EvidenceOrigin.AI);
            assertThat(e.getCreatedBy()).isNull();
            assertThat(e.getConflictType()).isNull();
            assertThat(e.getCreatedAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        });
        assertThat(saved).extracting(ItemEvidence::getDocumentChunkId).containsExactly(CHUNK_1, CHUNK_2);
        // 인용문이 청크에 있는지는 C가 직접 확인한다
        assertThat(saved).extracting(ItemEvidence::getLocationVerified).containsExactly(true, false);
        verify(changeRequestFacade).validateRequestItems(REVIEW_VERSION_ID, List.of(ITEM_A, ITEM_B));
    }

    @Test
    @DisplayName("청크를 못 찾았거나 기준선 밖이거나 같은 청크가 또 오면 그 근거만 저장하지 않는다")
    void skipsUnusableEvidences() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "out_of_scope");
        evidence(a, "F-07", 3, "간편결제는 제외한다.");
        evidence(a, "F-07", 3, "같은 조항의 다른 인용문");
        evidence(a, "X-99", 9, "없는 조항");
        evidence(a, "D-01", 1, "기준선 밖 문서");
        ((ObjectNode) a.path("evidence").get(0)).put("doc_version", DOC_VERSION_ID.toString());
        // doc_version이 UUID가 아닌 근거
        evidence(a, "F-07", 3, "데이터셋 ID").put("doc_version", "FSP-A-001-v1.0");
        givenChunk("F-07", 3, CHUNK_1, "간편결제는 제외한다.", Set.of(BASELINE_ID));
        when(projectFacade.findChunk(DOC_VERSION_ID, "X-99", 9)).thenReturn(Optional.empty());
        givenChunk("D-01", 1, CHUNK_2, "기준선 밖 문서", Set.of(UUID.randomUUID()));

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output);

        assertThat(savedEvidences()).extracting(ItemEvidence::getQuote).containsExactly("간편결제는 제외한다.");
    }

    @Test
    @DisplayName("approved_change면 E로 변경합의서 참조를 확인한다 (프로젝트·stableItemKey)")
    void approvedChangeChecksAgreement() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "approved_change");
        a.put("approved_change_ref", "agreement-ref");
        evidence(a, "F-07", 3, "간편결제는 제외한다.");
        givenChunk("F-07", 3, CHUNK_1, "간편결제는 제외한다.", Set.of(BASELINE_ID));

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output);

        verify(agreementFacade).validateApprovedChangeReference("agreement-ref", PROJECT_ID, KEY_A);
        assertThat(savedEvidences()).hasSize(1);
    }

    @Test
    @DisplayName("approved_change 참조가 근거로 인용된 기준선 변경합의서 문서 버전이면 E 확인 없이 통과한다 (Agent 2 계약)")
    void approvedChangeByBaselineChangeOrder() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "approved_change");
        a.put("approved_change_ref", DOC_VERSION_ID.toString());
        evidence(a, "CO-01", 1, "Jira 공용 조회를 승인한다.");
        givenChunk("CO-01", 1, CHUNK_1, "Jira 공용 조회를 승인한다.", Set.of(BASELINE_ID), "CHANGE_ORDER");

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output);

        verify(agreementFacade, never()).validateApprovedChangeReference(anyString(), any(), any());
        assertThat(savedEvidences()).hasSize(1);
    }

    @Test
    @DisplayName("참조 문서가 변경합의서가 아니고 확정 합의도 없으면(404) 결과 거부로 바꾼다 — 버려져 QUEUED로 멈추지 않게")
    void approvedChangeUnknownRefRejected() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "approved_change");
        a.put("approved_change_ref", DOC_VERSION_ID.toString());
        evidence(a, "F-07", 3, "인용");
        givenChunk("F-07", 3, CHUNK_1, "인용", Set.of(BASELINE_ID));
        doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "최종 합의를 찾을 수 없습니다."))
                .when(agreementFacade).validateApprovedChangeReference(DOC_VERSION_ID.toString(), PROJECT_ID, KEY_A);

        assertInvalid(output);
        verify(itemEvidenceRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("기준선 밖 변경합의서를 가리키면 E 확인으로 넘긴다")
    void changeOrderOutsideBaselineFallsBack() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "approved_change");
        a.put("approved_change_ref", DOC_VERSION_ID.toString());
        evidence(a, "CO-01", 1, "승인");
        givenChunk("CO-01", 1, CHUNK_1, "승인", Set.of(UUID.randomUUID()), "CHANGE_ORDER");
        doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND))
                .when(agreementFacade).validateApprovedChangeReference(DOC_VERSION_ID.toString(), PROJECT_ID, KEY_A);

        assertInvalid(output);
    }

    @Test
    @DisplayName("E 확인이 실패하면 그 예외를 그대로 던지고 근거를 저장하지 않는다")
    void agreementFailureRejectsAll() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, ITEM_A, "approved_change");
        a.put("approved_change_ref", "bad");
        evidence(a, "F-07", 3, "인용");
        doThrow(new BusinessException(GlobalErrorCode.INVALID_INPUT, "approved_change_ref 형식이 올바르지 않습니다."))
                .when(agreementFacade).validateApprovedChangeReference("bad", PROJECT_ID, KEY_A);

        assertThatThrownBy(() -> handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.INVALID_INPUT);
        verify(itemEvidenceRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("라벨 규칙 위반이면 결과 전체를 반영하지 않는다 (근거 없는 out_of_scope, 정보 없는 unclear, 참조 없는 approved_change)")
    void labelRuleViolations() {
        ObjectNode noEvidence = output();
        assessment(noEvidence, ITEM_A, "out_of_scope");
        assertInvalid(noEvidence);

        ObjectNode bareUnclear = output();
        assessment(bareUnclear, ITEM_A, "unclear");
        assertInvalid(bareUnclear);

        ObjectNode noRef = output();
        evidence(assessment(noRef, ITEM_A, "approved_change"), "F-07", 3, "인용");
        assertInvalid(noRef);

        verify(itemEvidenceRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("확인 질문이 있는 unclear 항목은 부족한 정보가 없어도 된다")
    void unclearWithQuestionIsValid() {
        ObjectNode output = output();
        assessment(output, ITEM_A, "unclear");
        output.putArray("questions").addObject().putArray("item_ids").add(ITEM_A.toString());

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output);

        assertThat(savedEvidences()).isEmpty();
    }

    @Test
    @DisplayName("분석 요청 때 보내지 않은 항목이 있으면 결과 전체를 반영하지 않는다")
    void unknownItemRejected() {
        ObjectNode output = output();
        ObjectNode a = assessment(output, UUID.randomUUID(), "unclear");
        a.putArray("missing_info").add("x");

        assertInvalid(output);
        verify(changeRequestFacade, never()).validateRequestItems(any(), any());
    }

    @Test
    @DisplayName("분석 입력이 없으면(C-01을 거치지 않음) 요청 항목 확인은 B 확인만 한다")
    void withoutInputSnapshotUsesB() {
        when(aiAnalysisFacade.getAnalysis(ANALYSIS_ID)).thenReturn(analysis(null));
        ObjectNode output = output();
        assessment(output, ITEM_A, "unclear").putArray("missing_info").add("x");

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output);

        verify(changeRequestFacade).validateRequestItems(REVIEW_VERSION_ID, List.of(ITEM_A));
    }

    @Test
    @DisplayName("B가 검토 버전 소속이 아니라고 하면 그 예외를 그대로 던진다")
    void itemNotInReviewVersion() {
        ObjectNode output = output();
        assessment(output, ITEM_A, "unclear").putArray("missing_info").add("x");
        doThrow(new BusinessException(GlobalErrorCode.INVALID_INPUT, "요청 항목이 검토 버전에 없습니다."))
                .when(changeRequestFacade).validateRequestItems(REVIEW_VERSION_ID, List.of(ITEM_A));

        assertThatThrownBy(() -> handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output))
                .isInstanceOf(BusinessException.class);
        verify(itemEvidenceRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("결과 상태가 ERROR이면 반영하지 않는다")
    void errorStatusRejected() {
        ObjectNode output = output();
        output.put("status", "ERROR");

        assertInvalid(output);
    }

    @Test
    @DisplayName("형식이 틀린 결과(스키마 버전)는 반영하지 않는다")
    void invalidFormatRejected() {
        ObjectNode output = output();
        ((ObjectNode) output.path("meta")).put("schema_version", "1.0.0");

        assertInvalid(output);
        verifyNoInteractions(changeRequestFacade, agreementFacade);
    }

    @Test
    @DisplayName("이 분석의 근거가 이미 있으면 아무것도 하지 않는다 (중복 전달)")
    void alreadyAppliedIsNoOp() {
        when(itemEvidenceRepository.existsByAiAnalysisId(ANALYSIS_ID)).thenReturn(true);

        handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output());

        verifyNoInteractions(aiAnalysisFacade, changeRequestFacade, projectFacade, agreementFacade);
        verify(itemEvidenceRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("실패 결과는 C가 저장할 것이 없다")
    void onFailedDoesNothing() {
        handler.onFailed(ANALYSIS_ID, "MODEL_TIMEOUT", true);

        verifyNoInteractions(aiAnalysisFacade, changeRequestFacade, projectFacade, agreementFacade, itemEvidenceRepository);
    }

    private void assertInvalid(ObjectNode output) {
        assertThatThrownBy(() -> handler.onCompleted(ANALYSIS_ID, REVIEW_VERSION_ID, output))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.ANALYSIS_RESULT_INVALID);
    }

    private void givenRequested(UUID... itemIds) {
        ObjectNode input = objectMapper.createObjectNode();
        ArrayNode items = input.putArray("items");
        for (UUID itemId : itemIds) {
            items.addObject().put("item_id", itemId.toString());
        }
        lenient().when(aiAnalysisFacade.getAnalysis(ANALYSIS_ID)).thenReturn(analysis(input));
    }

    private AiAnalysisView analysis(ObjectNode input) {
        return new AiAnalysisView(ANALYSIS_ID, REVIEW_VERSION_ID, "SCOPE", "QUEUED", input, null, null, false,
                UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC), null);
    }

    private void givenChunk(String section, int page, UUID chunkId, String text, Set<UUID> baselineIds) {
        givenChunk(section, page, chunkId, text, baselineIds, "FUNCTIONAL_SPEC");
    }

    private void givenChunk(String section, int page, UUID chunkId, String text, Set<UUID> baselineIds, String documentType) {
        lenient().when(projectFacade.findChunk(DOC_VERSION_ID, section, page)).thenReturn(Optional.of(chunkId));
        ChunkView chunk = new ChunkView(chunkId, text, page, section, 0, text.length(), DOC_VERSION_ID, 1, UUID.randomUUID(),
                "기능명세서", documentType, baselineIds);
        lenient().when(projectFacade.getChunks(anyList())).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return chunks.entrySet().stream().filter(e -> ids.contains(e.getKey()))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        });
        chunks.put(chunkId, chunk);
    }

    private ObjectNode output() {
        ObjectNode output = objectMapper.createObjectNode();
        output.putObject("meta").put("schema_version", "0.3.0");
        output.put("status", "READY_FOR_REVIEW");
        output.putArray("assessments");
        output.putArray("questions");
        return output;
    }

    private ObjectNode assessment(ObjectNode output, UUID itemId, String label) {
        ObjectNode assessment = ((ArrayNode) output.path("assessments")).addObject();
        assessment.put("item_id", itemId.toString());
        assessment.put("label", label);
        assessment.putArray("evidence");
        return assessment;
    }

    private ObjectNode evidence(ObjectNode assessment, String section, int page, String quote) {
        ObjectNode evidence = ((ArrayNode) assessment.path("evidence")).addObject();
        evidence.put("doc_id", UUID.randomUUID().toString());
        evidence.put("doc_version", DOC_VERSION_ID.toString());
        evidence.put("section_id", section);
        evidence.put("page", page);
        evidence.put("quote", quote);
        evidence.put("role", "basis");
        evidence.put("verified", true);
        return evidence;
    }

    @SuppressWarnings("unchecked")
    private List<ItemEvidence> savedEvidences() {
        ArgumentCaptor<List<ItemEvidence>> captor = ArgumentCaptor.forClass(List.class);
        verify(itemEvidenceRepository).saveAll(captor.capture());
        return captor.getValue();
    }
}
