package com.weave.project.controller;

import com.weave.project.dto.IngestResultRequest;
import com.weave.project.dto.ProcessingStatusResponse;
import com.weave.project.service.DocumentProcessingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * AI Server 전용 내부 API — 문서 색인 결과(A-MQ-02) 수신.
 * 서비스 토큰(X-Internal-Token)으로 인증한다(/internal/** 인터셉터). SQS 수신부가 생겨도 같은 처리 로직을 쓴다.
 */
@RestController
@RequestMapping("/internal/v1/document-versions")
@RequiredArgsConstructor
public class InternalDocumentIngestController {

    private final DocumentProcessingService processingService;

    @PostMapping("/{documentVersionId}/ingest-result")
    public ProcessingStatusResponse ingestResult(@PathVariable UUID documentVersionId,
                                                 @Valid @RequestBody IngestResultRequest request) {
        return processingService.applyIngestResult(documentVersionId, request);
    }
}
