package com.weave.common.ai.dispatch;

import com.weave.common.ai.service.AiAnalysisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 분석 요청이 커밋된 뒤 AI 서버로 보낸다 (커밋 전에 보내면 AI 결과가 아직 없는 분석을 찾을 수 있다).
 * 보내지 못하면 분석을 FAILED(DISPATCH_FAILED, 재시도 가능)로 남겨 QUEUED로 멈춰 있지 않게 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiAnalysisDispatchListener {

    static final String DISPATCH_FAILED = "DISPATCH_FAILED";

    private final AiAnalysisDispatcher dispatcher;
    private final AiAnalysisService aiAnalysisService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onRequested(AiAnalysisRequestedEvent event) {
        if (!dispatcher.supports(event.analysisType())) {
            log.info("[AI 분석 요청] 보내지 않음(AI 서버 미설정 또는 미지원 유형). aiAnalysisId={}, type={}",
                    event.aiAnalysisId(), event.analysisType());
            return;
        }
        try {
            dispatcher.dispatch(event.aiAnalysisId(), event.analysisType(), event.input());
            log.info("[AI 분석 요청] 전송. aiAnalysisId={}, type={}", event.aiAnalysisId(), event.analysisType());
        } catch (RuntimeException e) {
            log.warn("[AI 분석 요청] 전송 실패. aiAnalysisId={}, error={}", event.aiAnalysisId(), e.getClass().getSimpleName());
            aiAnalysisService.fail(event.aiAnalysisId(), DISPATCH_FAILED, true);
        }
    }
}
