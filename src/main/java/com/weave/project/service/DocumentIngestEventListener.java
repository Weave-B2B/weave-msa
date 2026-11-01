package com.weave.project.service;

import com.weave.project.dto.DocumentIngestRequestedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 색인 요청 이벤트 처리 — 트랜잭션 커밋 후 실행.
 * TODO(SQS 연동): 로그 대신 AI 서버 색인 요청 큐로 전송. 결과(A-MQ-02)는 DocumentProcessingService.applyIngestResult로 반영.
 */
@Slf4j
@Component
public class DocumentIngestEventListener {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onIngestRequested(DocumentIngestRequestedEvent event) {
        log.info("[색인 요청] SQS 연동 전 — 로그만 남김. requestId={}, documentVersionId={}, objectKey={}",
                event.requestId(), event.documentVersionId(), event.objectKey());
    }
}
