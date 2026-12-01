package com.weave.run.service;

import com.weave.changerequest.dto.ChangeRequestCreatedEvent;
import com.weave.run.facade.OrchestrationFacade;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 직접 등록한 변경 요청도 메일 수집 요청처럼 AI 초안(영향 산정·문서 초안까지)을 자동으로 만든다.
 * 등록 응답을 막지 않도록 별도 스레드에서 시작한다. 시작이 실패해도(기준선·단가표 없음 등) 등록은 그대로이며,
 * 화면의 'AI 분석 시작'으로 다시 시작할 수 있다. app.orchestration.auto-start=false면 끈다.
 */
@Slf4j
@Component
public class ManualRequestAutoStartListener {

    private final OrchestrationFacade orchestrationFacade;
    private final Executor executor;
    private final boolean enabled;

    public ManualRequestAutoStartListener(OrchestrationFacade orchestrationFacade,
                                          @Qualifier("orchestrationTaskExecutor") Executor executor,
                                          @Value("${app.orchestration.auto-start:true}") boolean enabled) {
        this.orchestrationFacade = orchestrationFacade;
        this.executor = executor;
        this.enabled = enabled;
    }

    @EventListener
    public void onCreated(ChangeRequestCreatedEvent event) {
        if (!enabled) {
            return;
        }
        executor.execute(() -> start(event));
    }

    void start(ChangeRequestCreatedEvent event) {
        try {
            if (orchestrationFacade.hasRun(event.changeRequestId())) {
                return;
            }
            orchestrationFacade.start(event.projectId(), event.changeRequestId(), event.actorMemberId());
            log.info("직접 등록 요청 AI 초안 자동 시작: changeRequestId={}", event.changeRequestId());
        } catch (RuntimeException e) {
            log.warn("직접 등록 요청 AI 초안 자동 시작 실패(화면에서 다시 시작 가능): changeRequestId={}, reason={}",
                    event.changeRequestId(), e.getMessage());
        }
    }
}
