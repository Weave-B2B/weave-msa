package com.weave.project.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.messaging.SqsMessageHandler;
import com.weave.global.messaging.SqsProperties;
import com.weave.project.dto.IngestResultRequest;
import com.weave.project.entity.enums.ProcessingFailedStage;
import jakarta.validation.Validator;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 색인 결과 큐 메시지(A-MQ-02) → 문서 처리 상태 반영 (HTTP의 /internal/v1/document-versions/{id}/ingest-result와 같은 처리).
 * 메시지에 documentVersionId가 있어야 한다. 형식 오류·반영 거부(4xx)는 다시 받아도 같으므로 버린다.
 * 최신 요청 ID의 결과만 반영되므로 같은 결과가 두 번 와도 괜찮다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "true")
public class IngestResultMessageHandler implements SqsMessageHandler {

    static final String RESULT_APPLY_FAILED = "RESULT_APPLY_FAILED";

    private final DocumentProcessingService processingService;
    private final SqsProperties properties;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    @Override
    public String queueUrl() {
        return properties.indexResultUrl();
    }

    @Override
    public void handle(String body) {
        Parsed parsed = parse(body);
        if (parsed == null) {
            log.error("[색인 결과] 형식 오류 메시지라 버림");
            return;
        }
        if (!validator.validate(parsed.request()).isEmpty()) {
            log.error("[색인 결과] 값 검증 실패라 버림 documentVersionId={}", parsed.documentVersionId());
            return;
        }
        try {
            processingService.applyIngestResult(parsed.documentVersionId(), parsed.request());
        } catch (BusinessException e) {
            if (e.getErrorCode().getStatus().is5xxServerError()) {
                throw e;
            }
            log.warn("[색인 결과] 반영할 수 없어 버림 documentVersionId={}, code={}", parsed.documentVersionId(),
                    e.getErrorCode().getCode());
        }
    }

    @Override
    public void giveUp(String body) {
        Parsed parsed = parse(body);
        if (parsed == null) {
            return;
        }
        processingService.applyIngestResult(parsed.documentVersionId(), new IngestResultRequest(
                IngestResultRequest.Status.FAILED, parsed.request().requestId(), ProcessingFailedStage.EMBED,
                RESULT_APPLY_FAILED, "색인 결과를 반영하지 못했습니다.", true,
                parsed.request().extractionVersion(), null, null));
    }

    private Parsed parse(String body) {
        try {
            JsonNode node = objectMapper.readTree(body);
            UUID documentVersionId = UUID.fromString(node.path("documentVersionId").asText());
            // AI가 붙이는 추가 필드(embeddingProfileId 등)는 무시한다
            IngestResultRequest request = objectMapper.readerFor(IngestResultRequest.class)
                    .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(node);
            return new Parsed(documentVersionId, request);
        } catch (Exception e) {
            return null;
        }
    }

    private record Parsed(UUID documentVersionId, IngestResultRequest request) {
    }
}
