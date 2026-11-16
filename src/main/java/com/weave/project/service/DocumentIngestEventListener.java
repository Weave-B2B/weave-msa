package com.weave.project.service;

import com.weave.project.dto.DocumentIngestRequestedEvent;
import com.weave.project.dto.IngestResultRequest;
import com.weave.project.entity.enums.ProcessingFailedStage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 색인 요청 이벤트 처리 — 트랜잭션 커밋 후 AI 서버로 보낸다 (커밋 전에 보내면 AI 결과가 아직 없는 요청 ID로 올 수 있다).
 * 보내지 못하면 FAILED(재시도 가능)로 남겨 처리 중으로 멈춰 있지 않게 한다. 사용자는 A-21 재시도로 다시 요청한다.
 * TODO(SQS 연동): HTTP 전송 대신 AI 서버 색인 요청 큐로 발행.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentIngestEventListener {

    static final String DISPATCH_FAILED = "DISPATCH_FAILED";

    private final DocumentIngestDispatcher dispatcher;
    private final DocumentProcessingService processingService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onIngestRequested(DocumentIngestRequestedEvent event) {
        if (!dispatcher.enabled()) {
            log.info("[색인 요청] AI 서버 주소(AI_SERVER_BASE_URL)가 없어 보내지 않음. requestId={}, documentVersionId={}",
                    event.requestId(), event.documentVersionId());
            return;
        }
        try {
            dispatcher.dispatch(event);
            log.info("[색인 요청] 전송. requestId={}, documentVersionId={}", event.requestId(), event.documentVersionId());
        } catch (RuntimeException e) {
            log.warn("[색인 요청] 전송 실패. documentVersionId={}, error={}", event.documentVersionId(), e.getClass().getSimpleName());
            processingService.applyIngestResult(event.documentVersionId(), new IngestResultRequest(
                    IngestResultRequest.Status.FAILED, event.requestId(), ProcessingFailedStage.EXTRACT,
                    DISPATCH_FAILED, "AI 서버에 색인 요청을 보내지 못했습니다.", true, null, null, null));
        }
    }
}
