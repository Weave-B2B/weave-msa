package com.weave.scope.service;

import com.weave.changerequest.dto.RequestItemContext;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.integration.ScopeProjectGateway.ChunkView;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.dto.CreateEvidenceRequest;
import com.weave.scope.dto.EvidenceDetailResponse;
import com.weave.scope.dto.EvidenceExclusionResponse;
import com.weave.scope.dto.EvidenceResponse;
import com.weave.scope.dto.ExcludeEvidenceRequest;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.enums.ConflictType;
import com.weave.scope.entity.enums.EvidenceOrigin;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvidenceServiceTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID REQUEST_ITEM_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID CHUNK_ID = UUID.randomUUID();
    private static final UUID BASELINE_ID = UUID.randomUUID();
    private static final String CHUNK_TEXT = "[A-F11][OUT] 구매 후기·별점·사진 리뷰: 리뷰·별점은 최초 범위 제외. 인용문";

    @Mock
    private ItemEvidenceRepository itemEvidenceRepository;

    @Mock
    private ScopeAccessChecker scopeAccessChecker;

    @Mock
    private ScopeProjectGateway projectFacade;

    @Mock
    private ScopeAuditRecorder scopeAuditRecorder;

    @InjectMocks
    private EvidenceService evidenceService;

    private final UUID savedEvidenceId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        // Repository가 Mock이라 save가 ID를 만들지 않는다 → 실제 저장처럼 ID를 채워 같은 객체를 돌려준다
        lenient().when(itemEvidenceRepository.save(any(ItemEvidence.class))).thenAnswer(invocation -> {
            ItemEvidence evidence = invocation.getArgument(0);
            ReflectionTestUtils.setField(evidence, "itemEvidenceId", savedEvidenceId);
            return evidence;
        });
        // 기본: 권한·항목 확인 통과(동결 안 됨), 청크는 검토 버전의 기준선 문서이고 본문에 인용문이 있음
        lenient().when(scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID))
                .thenReturn(new RequestItemContext(REQUEST_ITEM_ID, UUID.randomUUID(), PROJECT_ID, UUID.randomUUID(),
                        BASELINE_ID, null));
        lenient().when(projectFacade.getChunks(List.of(CHUNK_ID))).thenReturn(Map.of(CHUNK_ID, chunk(CHUNK_TEXT, Set.of(BASELINE_ID))));
    }

    @Test
    @DisplayName("수동 근거를 MANUAL 출처로 저장한다")
    void createSavesManualEvidence() {
        CreateEvidenceRequest request = new CreateEvidenceRequest(CHUNK_ID, "리뷰·별점은 최초 범위 제외", ConflictType.VERSION_CONFLICT);

        EvidenceResponse response = evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID, request);

        ArgumentCaptor<ItemEvidence> saved = ArgumentCaptor.forClass(ItemEvidence.class);
        verify(itemEvidenceRepository).save(saved.capture());
        assertThat(saved.getValue().getRequestItemId()).isEqualTo(REQUEST_ITEM_ID);
        assertThat(saved.getValue().getDocumentChunkId()).isEqualTo(CHUNK_ID);
        assertThat(saved.getValue().getQuote()).isEqualTo("리뷰·별점은 최초 범위 제외");
        assertThat(saved.getValue().getEvidenceOrigin()).isEqualTo(EvidenceOrigin.MANUAL);
        assertThat(saved.getValue().getConflictType()).isEqualTo(ConflictType.VERSION_CONFLICT);
        assertThat(saved.getValue().getAiAnalysisId()).isNull();
        assertThat(saved.getValue().getCreatedBy()).isEqualTo(ACTOR_ID);
        assertThat(saved.getValue().getCreatedAt()).isNotNull();
        assertThat(saved.getValue().getExcludedAt()).isNull();

        assertThat(response.itemEvidenceId()).isEqualTo(savedEvidenceId);
        assertThat(response.evidenceOrigin()).isEqualTo(EvidenceOrigin.MANUAL);
        assertThat(response.createdBy()).isEqualTo(ACTOR_ID);
    }

    @Test
    @DisplayName("청크·기준선·인용문 확인을 통과하면 locationVerified는 true다")
    void locationIsVerifiedAfterChunkCheck() {
        EvidenceResponse response = evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateEvidenceRequest(CHUNK_ID, "인용문", null));

        assertThat(response.locationVerified()).isTrue();
        assertThat(response.conflictType()).isNull();
    }

    @Test
    @DisplayName("근거 추가 전에 권한·항목·동결을 변경용으로 확인한다")
    void createChecksEditableItemFirst() {
        evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID, new CreateEvidenceRequest(CHUNK_ID, "인용문", null));

        verify(scopeAccessChecker).requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID);
    }

    @Test
    @DisplayName("동결된 검토 버전이면 409, A를 조회하지 않고 저장하지 않는다")
    void createOnFrozenReviewVersionReturns409() {
        when(scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.REVIEW_VERSION_FROZEN));

        assertCreateError(new CreateEvidenceRequest(CHUNK_ID, "인용문", null), ScopeErrorCode.REVIEW_VERSION_FROZEN);
        verify(projectFacade, never()).getChunks(any());
    }

    @Test
    @DisplayName("제외된 요청 항목이면 409, A를 조회하지 않고 저장하지 않는다")
    void createOnRetiredItemReturns409() {
        when(scopeAccessChecker.requireEditableItem(ACTOR_ID, PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.REQUEST_ITEM_RETIRED));

        assertCreateError(new CreateEvidenceRequest(CHUNK_ID, "인용문", null), ScopeErrorCode.REQUEST_ITEM_RETIRED);
        verify(projectFacade, never()).getChunks(any());
        verify(itemEvidenceRepository, never()).save(any());
    }

    @Test
    @DisplayName("없는 청크면 404")
    void missingChunkReturns404() {
        when(projectFacade.getChunks(List.of(CHUNK_ID))).thenReturn(Map.of());

        assertCreateError(new CreateEvidenceRequest(CHUNK_ID, "인용문", null), ScopeErrorCode.CHUNK_NOT_FOUND);
    }

    @Test
    @DisplayName("검토 버전의 기준선에 없는 문서의 청크면 400")
    void chunkOutsideBaselineReturns400() {
        when(projectFacade.getChunks(List.of(CHUNK_ID)))
                .thenReturn(Map.of(CHUNK_ID, chunk(CHUNK_TEXT, Set.of(UUID.randomUUID()))));

        assertCreateError(new CreateEvidenceRequest(CHUNK_ID, "인용문", null), ScopeErrorCode.CHUNK_NOT_IN_BASELINE);
    }

    @Test
    @DisplayName("청크 본문에 없는 인용문이면 400")
    void quoteNotInChunkReturns400() {
        assertCreateError(new CreateEvidenceRequest(CHUNK_ID, "사진 첨부는 범위 포함", null), ScopeErrorCode.QUOTE_NOT_IN_CHUNK);
    }

    @Test
    @DisplayName("인용문과 청크 본문의 띄어쓰기·줄바꿈이 달라도 같은 문장이면 통과한다")
    void quoteMatchesIgnoringWhitespace() {
        EvidenceResponse response = evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateEvidenceRequest(CHUNK_ID, "리뷰·별점은\n최초범위   제외", null));

        assertThat(response.locationVerified()).isTrue();
    }

    @Test
    @DisplayName("근거를 추가하면 저장한 근거로 감사 기록을 남긴다")
    void createRecordsAudit() {
        evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID, new CreateEvidenceRequest(CHUNK_ID, "인용문", null));

        ArgumentCaptor<ItemEvidence> audited = ArgumentCaptor.forClass(ItemEvidence.class);
        verify(scopeAuditRecorder).recordEvidenceCreated(eq(PROJECT_ID),
                eq(ACTOR_ID), audited.capture());
        assertThat(audited.getValue().getItemEvidenceId()).isEqualTo(savedEvidenceId);
    }

    @Test
    @DisplayName("감사 기록이 실패하면 예외를 그대로 던진다 (트랜잭션이 저장도 취소)")
    void createPropagatesAuditFailure() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(scopeAuditRecorder).recordEvidenceCreated(any(), any(), any());

        assertThatThrownBy(() -> evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateEvidenceRequest(CHUNK_ID, "인용문", null)))
                .isInstanceOf(BusinessException.class);
    }

    // 검증에 실패하면 저장·감사 기록을 하지 않는다
    private void assertCreateError(CreateEvidenceRequest request, Object expectedCode) {
        assertThatThrownBy(() -> evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expectedCode);
        verify(itemEvidenceRepository, never()).save(any());
        verify(scopeAuditRecorder, never()).recordEvidenceCreated(any(), any(), any());
    }

    private ChunkView chunk(String text, Set<UUID> baselineIds) {
        return new ChunkView(CHUNK_ID, text, 2, "F-11", 0, text.length(), UUID.randomUUID(), 1,
                UUID.randomUUID(), "기능명세서", "FUNCTIONAL_SPEC", baselineIds);
    }

    @Test
    @DisplayName("같은 항목에 같은 청크의 제외되지 않은 근거가 있으면 409")
    void duplicateEvidenceReturns409() {
        when(itemEvidenceRepository.existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(REQUEST_ITEM_ID, CHUNK_ID))
                .thenReturn(true);

        assertThatThrownBy(() -> evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateEvidenceRequest(CHUNK_ID, "인용문", null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.EVIDENCE_DUPLICATE);

        // 중복이면 저장·감사 기록을 하지 않는다
        verify(itemEvidenceRepository, never()).save(any());
        verify(scopeAuditRecorder, never()).recordEvidenceCreated(any(), any(), any());
    }

    @Test
    @DisplayName("근거를 제외하면 사유·제외자·시각을 기록한다")
    void excludeRecordsReasonActorAndTime() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));

        EvidenceExclusionResponse response = evidenceService.exclude(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID,
                new ExcludeEvidenceRequest("현재 기준선과 맞지 않음"));

        assertThat(evidence.getExcludedAt()).isNotNull();
        assertThat(evidence.getExcludedBy()).isEqualTo(ACTOR_ID);
        assertThat(evidence.getExclusionReason()).isEqualTo("현재 기준선과 맞지 않음");

        assertThat(response.itemEvidenceId()).isEqualTo(evidence.getItemEvidenceId());
        assertThat(response.requestItemId()).isEqualTo(REQUEST_ITEM_ID);
        assertThat(response.excludedBy()).isEqualTo(ACTOR_ID);
        assertThat(response.excludedAt()).isEqualTo(evidence.getExcludedAt());
        verify(scopeAccessChecker).requireProjectAccess(ACTOR_ID, PROJECT_ID);
        verify(scopeAccessChecker).requireEditableItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID);
        verify(scopeAuditRecorder).recordEvidenceExcluded(PROJECT_ID, ACTOR_ID, evidence);
    }

    @Test
    @DisplayName("근거 제외: 동결된 검토 버전이면 409, 제외·감사 기록을 하지 않는다")
    void excludeOnFrozenReviewVersionReturns409() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));
        when(scopeAccessChecker.requireEditableItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.REVIEW_VERSION_FROZEN));

        assertThatThrownBy(() -> evidenceService.exclude(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID,
                new ExcludeEvidenceRequest("사유")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.REVIEW_VERSION_FROZEN);
        assertThat(evidence.getExcludedAt()).isNull();
        verify(scopeAuditRecorder, never()).recordEvidenceExcluded(any(), any(), any());
    }

    @Test
    @DisplayName("근거 제외: 제외된 요청 항목의 근거면 409, 제외·감사 기록을 하지 않는다")
    void excludeOnRetiredItemReturns409() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));
        when(scopeAccessChecker.requireEditableItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.REQUEST_ITEM_RETIRED));

        assertThatThrownBy(() -> evidenceService.exclude(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID,
                new ExcludeEvidenceRequest("사유")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.REQUEST_ITEM_RETIRED);
        assertThat(evidence.getExcludedAt()).isNull();
        verify(scopeAuditRecorder, never()).recordEvidenceExcluded(any(), any(), any());
    }

    @Test
    @DisplayName("근거 제외: 다른 프로젝트의 근거면 404 SCOPE_EVIDENCE_NOT_FOUND, 제외하지 않는다")
    void excludeOtherProjectEvidenceReturns404() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));
        when(scopeAccessChecker.requireEditableItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.EVIDENCE_NOT_FOUND));

        assertThatThrownBy(() -> evidenceService.exclude(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID,
                new ExcludeEvidenceRequest("사유")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.EVIDENCE_NOT_FOUND);
        assertThat(evidence.getExcludedAt()).isNull();
    }

    @Test
    @DisplayName("근거 제외: 권한이 없으면 근거를 조회하지 않는다")
    void excludeWithoutAccessDoesNotLookUpEvidence() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(scopeAccessChecker).requireProjectAccess(ACTOR_ID, PROJECT_ID);

        assertThatThrownBy(() -> evidenceService.exclude(PROJECT_ID, UUID.randomUUID(), ACTOR_ID,
                new ExcludeEvidenceRequest("사유")))
                .isInstanceOf(BusinessException.class);
        verify(itemEvidenceRepository, never()).findById(any());
    }

    @Test
    @DisplayName("근거 제외: 감사 기록이 실패하면 예외를 그대로 던진다 (트랜잭션이 제외도 취소)")
    void excludePropagatesAuditFailure() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(scopeAuditRecorder).recordEvidenceExcluded(any(), any(), any());

        assertThatThrownBy(() -> evidenceService.exclude(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID,
                new ExcludeEvidenceRequest("사유")))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("없는 근거를 제외하면 404")
    void excludeMissingEvidenceReturns404() {
        UUID evidenceId = UUID.randomUUID();
        when(itemEvidenceRepository.findById(evidenceId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> evidenceService.exclude(PROJECT_ID, evidenceId, ACTOR_ID,
                new ExcludeEvidenceRequest("사유")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.EVIDENCE_NOT_FOUND);
    }

    @Test
    @DisplayName("이미 제외된 근거를 다시 제외하면 409이고 처음 기록은 바뀌지 않는다")
    void excludeTwiceReturns409() {
        ItemEvidence evidence = storedEvidence();
        OffsetDateTime firstExcludedAt = OffsetDateTime.now(ZoneOffset.UTC).minusDays(1);
        UUID firstActor = UUID.randomUUID();
        evidence.exclude("처음 사유", firstActor, firstExcludedAt);
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));

        assertThatThrownBy(() -> evidenceService.exclude(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID,
                new ExcludeEvidenceRequest("두 번째 사유")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.EVIDENCE_ALREADY_EXCLUDED);

        assertThat(evidence.getExclusionReason()).isEqualTo("처음 사유");
        assertThat(evidence.getExcludedBy()).isEqualTo(firstActor);
        assertThat(evidence.getExcludedAt()).isEqualTo(firstExcludedAt);
        verify(scopeAuditRecorder, never()).recordEvidenceExcluded(any(), any(), any());
    }

    @Test
    @DisplayName("근거 상세를 조회하면 근거 정보와 A 청크의 인용 위치를 돌려준다")
    void findDetailReturnsEvidenceWithSource() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));

        EvidenceDetailResponse response = evidenceService.findDetail(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID);

        assertThat(response.itemEvidenceId()).isEqualTo(evidence.getItemEvidenceId());
        assertThat(response.requestItemId()).isEqualTo(REQUEST_ITEM_ID);
        assertThat(response.quote()).isEqualTo("인용문");
        assertThat(response.evidenceOrigin()).isEqualTo(EvidenceOrigin.MANUAL);
        assertThat(response.aiAnalysisId()).isNull();
        assertThat(response.excluded()).isFalse();
        assertThat(response.excludedAt()).isNull();
        assertThat(response.source().documentChunkId()).isEqualTo(CHUNK_ID);
        assertThat(response.source().documentTitle()).isEqualTo("기능명세서");
        assertThat(response.source().documentType()).isEqualTo("FUNCTIONAL_SPEC");
        assertThat(response.source().documentVersionNo()).isEqualTo(1);
        assertThat(response.source().pageNumber()).isEqualTo(2);
        assertThat(response.source().paragraphRef()).isEqualTo("F-11");
    }

    @Test
    @DisplayName("근거 상세에서 A 청크를 찾지 못하면 오류 없이 인용 위치만 null")
    void findDetailWithoutChunkHasNullSource() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));
        when(projectFacade.getChunks(List.of(CHUNK_ID))).thenReturn(Map.of());

        EvidenceDetailResponse response = evidenceService.findDetail(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID);

        assertThat(response.itemEvidenceId()).isEqualTo(evidence.getItemEvidenceId());
        assertThat(response.source()).isNull();
    }

    @Test
    @DisplayName("근거 상세는 권한을 먼저 확인하고, 동결 여부는 보지 않는다")
    void findDetailChecksAccessWithoutFrozen() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));

        evidenceService.findDetail(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID);

        verify(scopeAccessChecker).requireProjectAccess(ACTOR_ID, PROJECT_ID);
        verify(scopeAccessChecker).requireItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID);
        verify(scopeAccessChecker, never()).requireEditableItemOfEvidence(any(), any());
    }

    @Test
    @DisplayName("근거 상세: 권한이 없으면 근거를 조회하지 않는다")
    void findDetailWithoutAccessDoesNotLookUpEvidence() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(scopeAccessChecker).requireProjectAccess(ACTOR_ID, PROJECT_ID);

        assertThatThrownBy(() -> evidenceService.findDetail(PROJECT_ID, UUID.randomUUID(), ACTOR_ID))
                .isInstanceOf(BusinessException.class);
        verify(itemEvidenceRepository, never()).findById(any());
    }

    @Test
    @DisplayName("근거 상세: 다른 프로젝트의 근거면 404 SCOPE_EVIDENCE_NOT_FOUND")
    void findDetailOfOtherProjectEvidenceReturns404() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));
        when(scopeAccessChecker.requireItemOfEvidence(PROJECT_ID, REQUEST_ITEM_ID))
                .thenThrow(new BusinessException(ScopeErrorCode.EVIDENCE_NOT_FOUND));

        assertThatThrownBy(() -> evidenceService.findDetail(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.EVIDENCE_NOT_FOUND);
        verify(projectFacade, never()).getChunks(any());
    }

    @Test
    @DisplayName("제외된 근거도 조회되고 제외 정보가 함께 나온다")
    void findDetailIncludesExclusion() {
        ItemEvidence evidence = storedEvidence();
        OffsetDateTime excludedAt = OffsetDateTime.now(ZoneOffset.UTC);
        evidence.exclude("기준선과 맞지 않음", ACTOR_ID, excludedAt);
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));

        EvidenceDetailResponse response = evidenceService.findDetail(PROJECT_ID, evidence.getItemEvidenceId(), ACTOR_ID);

        assertThat(response.excluded()).isTrue();
        assertThat(response.excludedAt()).isEqualTo(excludedAt);
        assertThat(response.excludedBy()).isEqualTo(ACTOR_ID);
        assertThat(response.exclusionReason()).isEqualTo("기준선과 맞지 않음");
    }

    @Test
    @DisplayName("없는 근거를 조회하면 404")
    void findDetailMissingEvidenceReturns404() {
        UUID evidenceId = UUID.randomUUID();
        when(itemEvidenceRepository.findById(evidenceId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> evidenceService.findDetail(PROJECT_ID, evidenceId, ACTOR_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ScopeErrorCode.EVIDENCE_NOT_FOUND);
    }

    // DB 없이 만든 근거라 ID는 직접 채운다
    private ItemEvidence storedEvidence() {
        ItemEvidence evidence = ItemEvidence.createManual(REQUEST_ITEM_ID, CHUNK_ID, "인용문", null, false,
                UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC));
        ReflectionTestUtils.setField(evidence, "itemEvidenceId", UUID.randomUUID());
        return evidence;
    }
}
