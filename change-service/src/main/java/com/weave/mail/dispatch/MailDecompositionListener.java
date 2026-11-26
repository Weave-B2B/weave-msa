package com.weave.mail.dispatch;

import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.dto.DecompositionCompletedEvent;
import com.weave.run.facade.OrchestrationFacade;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 자동 수집 CR의 Agent 1 결과 분기 (#111). 항목 저장이 커밋된 뒤 별도 스레드에서 처리한다.
 * <pre>
 * function 0개 + Run 없음      → CLOSED (변경 요청 아님)
 * function 있음 + Run 있음     → needs_reanalysis (진행 중 CR에 온 회신, 재실행은 PM 판단)
 * function 있음 + Run 없음     → (CLOSED였으면 재개) 오케스트레이션 시작
 * </pre>
 */
@Slf4j
@Component
public class MailDecompositionListener {

    private final ExternalMailIntakeFacade intakeFacade;
    private final OrchestrationFacade orchestrationFacade;
    private final Executor executor;

    public MailDecompositionListener(ExternalMailIntakeFacade intakeFacade, OrchestrationFacade orchestrationFacade,
                                     @Qualifier("mailTaskExecutor") Executor executor) {
        this.intakeFacade = intakeFacade;
        this.orchestrationFacade = orchestrationFacade;
        this.executor = executor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCompleted(DecompositionCompletedEvent event) {
        executor.execute(() -> handle(event));
    }

    void handle(DecompositionCompletedEvent event) {
        try {
            if (!intakeFacade.isExternalMailRequest(event.changeRequestId())) {
                return;
            }
            boolean hasRun = orchestrationFacade.hasRun(event.changeRequestId());
            String status = intakeFacade.getProgressStatus(event.changeRequestId());

            if (event.functionItemCount() == 0) {
                if (!hasRun && !ExternalMailIntakeFacade.CLOSED.equals(status)) {
                    intakeFacade.close(event.changeRequestId());
                    log.info("[Gmail] function 항목 없음 → CLOSED. changeRequestId={}", event.changeRequestId());
                }
                return;
            }
            if (hasRun) {
                intakeFacade.markNeedsReanalysis(event.changeRequestId());
                log.info("[Gmail] 진행 중 CR 회신 → 재분석 필요 표시. changeRequestId={}", event.changeRequestId());
                return;
            }
            if (ExternalMailIntakeFacade.CLOSED.equals(status)) {
                intakeFacade.reopen(event.changeRequestId());
                log.info("[Gmail] 종결 CR 재개. changeRequestId={}", event.changeRequestId());
            }
            var runId = orchestrationFacade.start(event.projectId(), event.changeRequestId(), event.requestedBy());
            log.info("[Gmail] 오케스트레이션 시작. changeRequestId={}, runId={}", event.changeRequestId(), runId);
        } catch (RuntimeException e) {
            // 항목은 저장돼 있으므로 PM이 화면에서 직접 실행할 수 있다
            log.warn("[Gmail] 분해 후속 처리 실패. changeRequestId={}, error={}",
                    event.changeRequestId(), e.getClass().getSimpleName());
        }
    }
}
