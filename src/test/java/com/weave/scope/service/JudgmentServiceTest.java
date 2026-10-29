package com.weave.scope.service;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.dto.CreateJudgmentRequest;
import com.weave.scope.dto.JudgmentResponse;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.JudgmentEvidence;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.entity.enums.ScopeStatus;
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
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
                GlobalErrorCode.INVALID_INPUT);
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

    private void assertError(CreateJudgmentRequest request, Object expectedCode) {
        assertThatThrownBy(() -> judgmentService.create(PROJECT_ID, REQUEST_ITEM_ID, ACTOR_ID, request))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expectedCode);

        // 검증에 실패하면 아무것도 저장하지 않는다
        verify(pmJudgmentRepository, never()).save(any());
        verify(judgmentEvidenceRepository, never()).saveAll(anyList());
    }

    // ItemEvidence 생성 메서드는 C-07에서 추가 예정이라 테스트에서는 필드를 직접 채운다
    private ItemEvidence evidence(UUID requestItemId, OffsetDateTime excludedAt) {
        ItemEvidence evidence = BeanUtils.instantiateClass(ItemEvidence.class);
        ReflectionTestUtils.setField(evidence, "itemEvidenceId", UUID.randomUUID());
        ReflectionTestUtils.setField(evidence, "requestItemId", requestItemId);
        ReflectionTestUtils.setField(evidence, "excludedAt", excludedAt);
        return evidence;
    }
}
