package com.weave.scope.service;

import com.weave.common.dto.AuditRecord;
import com.weave.common.facade.CommonFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.dto.ProjectMembershipContext;
import com.weave.project.facade.ProjectFacade;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.entity.PmJudgment;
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
    private CommonFacade commonFacade;

    @Mock
    private ProjectFacade projectFacade;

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
