package com.weave.scope.service;

import com.weave.scope.integration.ScopeIdentityGateway.AuditRecord;
import com.weave.scope.integration.ScopeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.integration.ScopeProjectGateway.ProjectMembershipContext;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.entity.enums.ConflictType;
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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScopeAuditRecorderTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID COMPANY_ID = UUID.randomUUID();
    private static final UUID REQUEST_ITEM_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();

    @Mock
    private ScopeIdentityGateway commonFacade;

    @Mock
    private ScopeProjectGateway projectFacade;

    @InjectMocks
    private ScopeAuditRecorder scopeAuditRecorder;

    @Test
    @DisplayName("판단 감사 기록: A에서 구한 회사 ID와 직전·새 판단을 G에 넘긴다")
    void recordJudgmentWithPrevious() {
        when(projectFacade.findMembershipContext(PROJECT_ID))
                .thenReturn(Optional.of(new ProjectMembershipContext(PROJECT_ID, COMPANY_ID)));
        PmJudgment previous = judgment(ScopeStatus.UNCLEAR, "고객 확인 필요");
        PmJudgment saved = judgment(ScopeStatus.OUT_OF_SCOPE, null);
        UUID evidenceId = UUID.randomUUID();

        scopeAuditRecorder.recordJudgment(PROJECT_ID, ACTOR_ID, previous, saved, List.of(evidenceId));

        AuditRecord record = captureRecord();
        assertThat(record.companyId()).isEqualTo(COMPANY_ID);
        assertThat(record.projectId()).isEqualTo(PROJECT_ID);
        assertThat(record.targetType()).isEqualTo("PM_JUDGMENT");
        assertThat(record.targetId()).isEqualTo(saved.getPmJudgmentId());
        assertThat(record.action()).isEqualTo("CREATE");
        assertThat(record.changedBy()).isEqualTo(ACTOR_ID);
        assertThat(record.occurredAt()).isEqualTo(saved.getJudgedAt());
        assertThat(record.before())
                .containsEntry("pmJudgmentId", previous.getPmJudgmentId().toString())
                .containsEntry("scopeStatus", "UNCLEAR")
                .containsEntry("judgmentReason", "고객 확인 필요");
        // 사유를 안 쓴 판단도 키는 남긴다 (값 null)
        assertThat(record.after())
                .containsEntry("scopeStatus", "OUT_OF_SCOPE")
                .containsEntry("judgmentReason", null)
                .containsEntry("evidenceIds", List.of(evidenceId.toString()));
    }

    @Test
    @DisplayName("판단 감사 기록: 첫 판단이면 before는 비어 있다")
    void recordFirstJudgment() {
        when(projectFacade.findMembershipContext(PROJECT_ID))
                .thenReturn(Optional.of(new ProjectMembershipContext(PROJECT_ID, COMPANY_ID)));

        scopeAuditRecorder.recordJudgment(PROJECT_ID, ACTOR_ID, null, judgment(ScopeStatus.IN_SCOPE, null), List.of());

        AuditRecord record = captureRecord();
        assertThat(record.before()).isEmpty();
        assertThat(record.after()).containsEntry("evidenceIds", List.of());
    }

    @Test
    @DisplayName("근거 추가 감사 기록: before는 비어 있고 after에 추가한 근거가 들어간다")
    void recordEvidenceCreated() {
        when(projectFacade.findMembershipContext(PROJECT_ID))
                .thenReturn(Optional.of(new ProjectMembershipContext(PROJECT_ID, COMPANY_ID)));
        UUID chunkId = UUID.randomUUID();
        ItemEvidence evidence = ItemEvidence.createManual(REQUEST_ITEM_ID, chunkId, "리뷰·별점은 최초 범위 제외",
                ConflictType.VERSION_CONFLICT, true, ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC));
        ReflectionTestUtils.setField(evidence, "itemEvidenceId", UUID.randomUUID());

        scopeAuditRecorder.recordEvidenceCreated(PROJECT_ID, ACTOR_ID, evidence);

        AuditRecord record = captureRecord();
        assertThat(record.companyId()).isEqualTo(COMPANY_ID);
        assertThat(record.targetType()).isEqualTo("ITEM_EVIDENCE");
        assertThat(record.targetId()).isEqualTo(evidence.getItemEvidenceId());
        assertThat(record.action()).isEqualTo("CREATE");
        assertThat(record.changedBy()).isEqualTo(ACTOR_ID);
        assertThat(record.occurredAt()).isEqualTo(evidence.getCreatedAt());
        assertThat(record.before()).isEmpty();
        assertThat(record.after())
                .containsEntry("requestItemId", REQUEST_ITEM_ID.toString())
                .containsEntry("documentChunkId", chunkId.toString())
                .containsEntry("quote", "리뷰·별점은 최초 범위 제외")
                .containsEntry("evidenceOrigin", "MANUAL")
                .containsEntry("conflictType", "VERSION_CONFLICT")
                .containsEntry("locationVerified", true);
    }

    @Test
    @DisplayName("근거 제외 감사 기록: before = 제외 전, after = 제외 기록, reason = 제외 사유")
    void recordEvidenceExcluded() {
        when(projectFacade.findMembershipContext(PROJECT_ID))
                .thenReturn(Optional.of(new ProjectMembershipContext(PROJECT_ID, COMPANY_ID)));
        ItemEvidence evidence = ItemEvidence.createManual(REQUEST_ITEM_ID, UUID.randomUUID(), "인용문", null, true,
                UUID.randomUUID(), OffsetDateTime.now(ZoneOffset.UTC).minusDays(1));
        ReflectionTestUtils.setField(evidence, "itemEvidenceId", UUID.randomUUID());
        OffsetDateTime excludedAt = OffsetDateTime.now(ZoneOffset.UTC);
        evidence.exclude("현재 기준선과 맞지 않음", ACTOR_ID, excludedAt);

        scopeAuditRecorder.recordEvidenceExcluded(PROJECT_ID, ACTOR_ID, evidence);

        AuditRecord record = captureRecord();
        assertThat(record.targetType()).isEqualTo("ITEM_EVIDENCE");
        assertThat(record.targetId()).isEqualTo(evidence.getItemEvidenceId());
        assertThat(record.action()).isEqualTo("EXCLUDE");
        assertThat(record.changedBy()).isEqualTo(ACTOR_ID);
        assertThat(record.reason()).isEqualTo("현재 기준선과 맞지 않음");
        assertThat(record.occurredAt()).isEqualTo(excludedAt);
        assertThat(record.before()).containsEntry("excluded", false);
        assertThat(record.after())
                .containsEntry("excluded", true)
                .containsEntry("excludedBy", ACTOR_ID.toString())
                .containsEntry("excludedAt", excludedAt.toString());
    }

    @Test
    @DisplayName("프로젝트를 찾지 못하면 404, G를 호출하지 않는다")
    void missingProjectReturns404() {
        when(projectFacade.findMembershipContext(PROJECT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> scopeAuditRecorder.recordJudgment(
                PROJECT_ID, ACTOR_ID, null, judgment(ScopeStatus.IN_SCOPE, null), List.of()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.NOT_FOUND);
        verify(commonFacade, never()).recordAudit(any());
    }

    private AuditRecord captureRecord() {
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(commonFacade).recordAudit(captor.capture());
        return captor.getValue();
    }

    private PmJudgment judgment(ScopeStatus status, String reason) {
        PmJudgment judgment = PmJudgment.create(REQUEST_ITEM_ID, ACTOR_ID, status, reason, OffsetDateTime.now(ZoneOffset.UTC));
        ReflectionTestUtils.setField(judgment, "pmJudgmentId", UUID.randomUUID());
        return judgment;
    }
}
