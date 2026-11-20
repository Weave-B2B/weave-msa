package com.weave.project.service;

import com.weave.project.dto.DocumentIngestRequestedEvent;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 색인 요청(A-MQ-01)을 AI로 보낸다. app.sqs.enabled에 따라 HTTP({@link HttpDocumentIngestDispatcher})
 * 또는 색인 요청 큐({@link SqsDocumentIngestDispatcher}). 결과(A-MQ-02)는 내부 API 또는 색인 결과 큐로 돌아온다.
 */
public interface DocumentIngestDispatcher {

    /** 보낼 곳이 설정되어 있는지. 아니면 보내지 않는다 (요청은 처리 중으로 남는다) */
    boolean enabled();

    /** 실패하면 예외 (호출한 쪽이 DISPATCH_FAILED로 남긴다) */
    void dispatch(DocumentIngestRequestedEvent event);

    /** A-MQ-01 본문. HTTP 요청 본문과 큐 메시지 본문이 같다 */
    static Map<String, Object> body(DocumentIngestRequestedEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", event.requestId());
        body.put("companyId", event.companyId());
        body.put("projectId", event.projectId());
        body.put("documentId", event.documentId());
        body.put("documentVersionId", event.documentVersionId());
        body.put("fileObjectId", event.fileObjectId());
        body.put("objectKey", event.objectKey());
        body.put("mimeType", event.mimeType());
        return body;
    }
}
