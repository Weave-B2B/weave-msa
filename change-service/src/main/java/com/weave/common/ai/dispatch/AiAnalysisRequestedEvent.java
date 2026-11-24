package com.weave.common.ai.dispatch;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

/** ai_analysis가 QUEUED로 저장됨. 커밋 후 AI 서버로 보낸다 ({@link AiAnalysisDispatchListener}) */
public record AiAnalysisRequestedEvent(UUID aiAnalysisId, String analysisType, JsonNode input) {
}
