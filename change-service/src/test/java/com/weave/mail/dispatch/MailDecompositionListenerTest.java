package com.weave.mail.dispatch;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.dto.DecompositionCompletedEvent;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.facade.OrchestrationFacade;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MailDecompositionListenerTest {

    private final ExternalMailIntakeFacade intake = mock(ExternalMailIntakeFacade.class);
    private final OrchestrationFacade orchestration = mock(OrchestrationFacade.class);
    private final MailDecompositionListener listener = new MailDecompositionListener(intake, orchestration, Runnable::run);

    private final UUID projectId = UUID.randomUUID();
    private final UUID crId = UUID.randomUUID();
    private final UUID memberId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(intake.isExternalMailRequest(crId)).thenReturn(true);
        when(intake.getProgressStatus(crId)).thenReturn("RECEIVED");
    }

    private DecompositionCompletedEvent event(int functionCount) {
        return new DecompositionCompletedEvent(projectId, crId, UUID.randomUUID(), memberId, functionCount);
    }

    @Test
    void 수동_등록_CR은_건드리지_않는다() {
        when(intake.isExternalMailRequest(crId)).thenReturn(false);

        listener.onCompleted(event(0));

        verify(orchestration, never()).start(any(), any(), any());
    }

    @Test
    void function_항목이_없으면_CR은_그대로_두고_오케스트레이션만_생략한다() {
        listener.onCompleted(event(0));

        verify(orchestration, never()).start(any(), any(), any());
        verify(intake, never()).applyIntake(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
        verify(intake, never()).markNeedsReanalysis(any());
    }

    @Test
    void 회신_항목만_있어도_오케스트레이션을_시작한다() {
        when(orchestration.hasRun(crId)).thenReturn(false);

        listener.onCompleted(new DecompositionCompletedEvent(projectId, crId, UUID.randomUUID(), memberId, 0, 1));

        verify(orchestration).start(projectId, crId, memberId);
    }

    @Test
    void function_항목이_있으면_오케스트레이션을_시작한다() {
        listener.onCompleted(event(2));

        verify(orchestration).start(projectId, crId, memberId);
        verify(intake, never()).reopen(any());
        verify(intake).clearAutoStartFailure(crId);
        verify(intake, never()).recordAutoStartFailure(any(), any());
    }

    @Test
    void 자동_시작이_업무_오류로_실패하면_사유를_남긴다() {
        when(orchestration.start(projectId, crId, memberId))
                .thenThrow(new BusinessException(GlobalErrorCode.CONFLICT, "프로젝트에 유효한 현재 단가표가 없습니다."));

        listener.onCompleted(event(2));

        verify(intake).recordAutoStartFailure(eq(crId), contains("프로젝트에 유효한 현재 단가표가 없습니다."));
        verify(intake, never()).clearAutoStartFailure(any());
    }

    @Test
    void 자동_시작이_예상치_못한_오류로_실패하면_내부_내용_없이_사유를_남긴다() {
        when(orchestration.start(projectId, crId, memberId)).thenThrow(new IllegalStateException("db password=x"));

        listener.onCompleted(event(2));

        verify(intake).recordAutoStartFailure(eq(crId), argThat(reason -> !reason.contains("password")));
    }

    @Test
    void 이전_방식으로_종결된_CR에_기능_요청_회신이_오면_재개_후_시작한다() {
        when(intake.getProgressStatus(crId)).thenReturn("CLOSED");

        listener.onCompleted(event(1));

        verify(intake).reopen(crId);
        verify(orchestration).start(projectId, crId, memberId);
    }

    @Test
    void Run이_있는_진행_중_CR은_재분석_필요로만_표시한다() {
        when(orchestration.hasRun(crId)).thenReturn(true);

        listener.onCompleted(event(1));

        verify(intake).markNeedsReanalysis(crId);
        verify(orchestration, never()).start(any(), any(), any());
    }

    @Test
    void 진행_중_CR에_기능_없는_회신이_와도_상태를_바꾸지_않는다() {
        when(orchestration.hasRun(crId)).thenReturn(true);

        listener.onCompleted(event(0));

        verify(intake, never()).markNeedsReanalysis(any());
        verify(intake, never()).reopen(any());
    }

    @Test
    void 판정_확정된_CR에_회신이_오면_재분석하지_않는다() {
        when(orchestration.hasRun(crId)).thenReturn(true);
        when(intake.isJudgmentConfirmed(crId)).thenReturn(true);
        listener.onCompleted(event(1));
        verify(intake, never()).markNeedsReanalysis(any());
        verify(orchestration, never()).start(any(), any(), any());
    }
}
