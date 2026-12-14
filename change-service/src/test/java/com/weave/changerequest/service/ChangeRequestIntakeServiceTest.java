package com.weave.changerequest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.global.exception.BusinessException;
import com.weave.run.facade.OrchestrationFacade;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChangeRequestIntakeServiceTest {

    private final ChangeRequestRepository repository = mock(ChangeRequestRepository.class);
    private final ChangeIdentityGateway identity = mock(ChangeIdentityGateway.class);
    private final ChangeRequestAuditService audit = mock(ChangeRequestAuditService.class);
    private final OrchestrationFacade orchestration = mock(OrchestrationFacade.class);
    private final ChangeRequestIntakeService service =
            new ChangeRequestIntakeService(repository, identity, audit, orchestration, "RECEIVED");

    private final UUID projectId = UUID.randomUUID();
    private final UUID crId = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private ChangeRequest cr;

    @BeforeEach
    void setUp() {
        cr = ChangeRequest.create(projectId, null, "CR-1", "제목", "NORMAL", "RECEIVED",
                OffsetDateTime.now(ZoneOffset.UTC), actor);
        cr.recordIntake("OTHER", 0.4, "애매함", true);
        when(repository.findForReviewCreation(projectId, crId)).thenReturn(Optional.of(cr));
    }

    @Test
    void 제외하면_DISMISSED로_바꾸고_검토_필요를_해제한다() {
        service.dismiss(projectId, crId, actor);

        assertThat(cr.getProgressStatus()).isEqualTo("DISMISSED");
        assertThat(cr.isIntakeReviewRequired()).isFalse();
        verify(identity).assertChangeRequestPermission(actor, projectId, ChangeRequestAction.CREATE);
        verify(audit).record(eq(projectId), eq(actor), eq("CHANGE_REQUEST"), eq(crId), eq("DISMISS"), any(), any(), any(), any());
    }

    @Test
    void AI_분석을_시작한_요청은_제외할_수_없다() {
        when(orchestration.hasRun(crId)).thenReturn(true);

        assertThatThrownBy(() -> service.dismiss(projectId, crId, actor))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ChangeRequestErrorCode.ANALYSIS_STARTED);
        assertThat(cr.getProgressStatus()).isEqualTo("RECEIVED");
    }

    @Test
    void 확정하면_제외된_요청을_초기_상태로_복원한다() {
        cr.changeProgressStatus("DISMISSED");

        service.accept(projectId, crId, actor);

        assertThat(cr.getProgressStatus()).isEqualTo("RECEIVED");
        assertThat(cr.isIntakeReviewRequired()).isFalse();
    }

    @Test
    void 확정은_진행_중인_상태를_바꾸지_않는다() {
        cr.changeProgressStatus("IN_REVIEW");

        service.accept(projectId, crId, actor);

        assertThat(cr.getProgressStatus()).isEqualTo("IN_REVIEW");
    }
}
