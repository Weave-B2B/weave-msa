package com.weave.mail.dispatch;

import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.dto.DecompositionCompletedEvent;
import com.weave.run.facade.OrchestrationFacade;
import com.weave.global.exception.BusinessException;
import java.util.UUID;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 자동 수집 CR의 Agent 1 결과 분기 (#111). 항목 저장이 커밋된 뒤 별도 스레드에서 처리한다.
 * <pre>
 * function·회신 항목 0개      → 오케스트레이션만 생략 (CR 유지. 변경요청 여부는 수집 시 의도 분류로 정한다, #85)
 * 회신 항목만 있음            → function 있음과 같이 처리 (진행 현황·일정 조율도 답장이 필요하다, #147)
 * function 있음 + Run 있음     → needs_reanalysis (진행 중 CR에 온 회신, 재실행은 PM 판단)
 * function 있음 + Run 없음     → (이전 방식으로 CLOSED됐으면 재개) 오케스트레이션 시작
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
            if (event.functionItemCount() == 0 && event.replyItemCount() == 0) {
                log.info("[Gmail] 분석·회신할 항목 없음 → 오케스트레이션 생략. changeRequestId={}", event.changeRequestId());
                return;
            }
            boolean hasRun = orchestrationFacade.hasRun(event.changeRequestId());
            String status = intakeFacade.getProgressStatus(event.changeRequestId());
            if (hasRun) {
                // 재분석은 판정 확정 전에만. 확정된 요청은 원문만 붙이고 PM이 판단한다
                if (intakeFacade.isJudgmentConfirmed(event.changeRequestId())) {
                    log.info("[Gmail] 판정 확정 CR 회신 → 재분석 생략. changeRequestId={}", event.changeRequestId());
                    return;
                }
                intakeFacade.markNeedsReanalysis(event.changeRequestId());
                log.info("[Gmail] 진행 중 CR 회신 → 재분석 필요 표시. changeRequestId={}", event.changeRequestId());
                return;
            }
            if (ExternalMailIntakeFacade.CLOSED.equals(status)) {
                intakeFacade.reopen(event.changeRequestId());
                log.info("[Gmail] 종결 CR 재개. changeRequestId={}", event.changeRequestId());
            }
            startOrchestration(event);
        } catch (RuntimeException e) {
            // 항목은 저장돼 있으므로 PM이 화면에서 직접 실행할 수 있다
            log.warn("[Gmail] 분해 후속 처리 실패. changeRequestId={}, error={}",
                    event.changeRequestId(), e.getClass().getSimpleName());
        }
    }

    /** 자동 시작. 실패하면 사유를 변경 요청에 남겨 화면에서 보이게 한다 (#90) */
    private void startOrchestration(DecompositionCompletedEvent event) {
        UUID runId;
        try {
            runId = orchestrationFacade.start(event.projectId(), event.changeRequestId(), event.requestedBy());
        } catch (RuntimeException e) {
            intakeFacade.recordAutoStartFailure(event.changeRequestId(), failureReason(e));
            log.warn("[Gmail] 오케스트레이션 자동 시작 실패. changeRequestId={}, error={}",
                    event.changeRequestId(), e.getClass().getSimpleName());
            return;
        }
        intakeFacade.clearAutoStartFailure(event.changeRequestId());
        log.info("[Gmail] 오케스트레이션 시작. changeRequestId={}, runId={}", event.changeRequestId(), runId);
    }

    /** 업무 예외(단가표·기준선 없음 등)는 사용자용 메시지를 그대로 쓰고, 그 밖의 오류는 내부 내용을 노출하지 않는다 */
    static String failureReason(RuntimeException e) {
        if (e instanceof BusinessException && e.getMessage() != null && !e.getMessage().isBlank()) {
            return e.getMessage() + " 원인을 해결한 뒤 화면에서 AI 분석을 시작해 주세요.";
        }
        return "AI 분석을 자동으로 시작하지 못했습니다. 화면에서 AI 분석을 다시 시작해 주세요.";
    }
}
