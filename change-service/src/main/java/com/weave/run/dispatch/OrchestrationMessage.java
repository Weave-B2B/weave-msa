package com.weave.run.dispatch;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** AI 이어 실행 요청 본문. 분석 요청 큐와 HTTP 입구(/internal/v1/orchestrations)가 같은 형식을 쓴다 */
final class OrchestrationMessage {

    static final String TYPE = "ORCHESTRATION";

    private OrchestrationMessage() {
    }

    static Map<String, Object> body(UUID actorMemberId, UUID runId, int expectedStateRevision) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("analysisType", TYPE);
        body.put("runId", runId.toString());
        body.put("actorMemberId", actorMemberId.toString());
        body.put("expectedStateRevision", expectedStateRevision);
        body.put("operationId", "orch-" + UUID.randomUUID());
        return body;
    }
}
