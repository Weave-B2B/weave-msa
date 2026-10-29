package com.weave.scope.service;

import com.weave.global.exception.BusinessException;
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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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

    @Mock
    private ItemEvidenceRepository itemEvidenceRepository;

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
    @DisplayName("A 연동 전에는 인용문 위치를 확인하지 못해 locationVerified는 false다")
    void locationIsNotVerifiedBeforeChunkLookup() {
        EvidenceResponse response = evidenceService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID,
                new CreateEvidenceRequest(CHUNK_ID, "인용문", null));

        assertThat(response.locationVerified()).isFalse();
        assertThat(response.conflictType()).isNull();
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

        // 중복이면 저장하지 않는다
        verify(itemEvidenceRepository, never()).save(any());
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
    }

    @Test
    @DisplayName("근거 상세를 조회하면 근거 정보를 돌려주고, A 연동 전이라 인용 위치는 null이다")
    void findDetailReturnsEvidenceWithoutSource() {
        ItemEvidence evidence = storedEvidence();
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));

        EvidenceDetailResponse response = evidenceService.findDetail(PROJECT_ID, evidence.getItemEvidenceId());

        assertThat(response.itemEvidenceId()).isEqualTo(evidence.getItemEvidenceId());
        assertThat(response.requestItemId()).isEqualTo(REQUEST_ITEM_ID);
        assertThat(response.quote()).isEqualTo("인용문");
        assertThat(response.evidenceOrigin()).isEqualTo(EvidenceOrigin.MANUAL);
        assertThat(response.aiAnalysisId()).isNull();
        assertThat(response.excluded()).isFalse();
        assertThat(response.excludedAt()).isNull();
        assertThat(response.source()).isNull();
    }

    @Test
    @DisplayName("제외된 근거도 조회되고 제외 정보가 함께 나온다")
    void findDetailIncludesExclusion() {
        ItemEvidence evidence = storedEvidence();
        OffsetDateTime excludedAt = OffsetDateTime.now(ZoneOffset.UTC);
        evidence.exclude("기준선과 맞지 않음", ACTOR_ID, excludedAt);
        when(itemEvidenceRepository.findById(evidence.getItemEvidenceId())).thenReturn(Optional.of(evidence));

        EvidenceDetailResponse response = evidenceService.findDetail(PROJECT_ID, evidence.getItemEvidenceId());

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

        assertThatThrownBy(() -> evidenceService.findDetail(PROJECT_ID, evidenceId))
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
