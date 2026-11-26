package com.weave.project.dto;

import com.weave.project.entity.enums.ProcessingFailedStage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * 색인 결과 (A-MQ-02). 지금은 DEV-01이 받고, SQS 수신부가 생기면 같은 형식으로 처리한다.
 * FAILED일 때 failedStage·errorCode·retryable 필수 (서비스에서 확인).
 */
public record IngestResultRequest(
        @NotNull Status status,
        /** 비우면 최신 요청으로 처리 */
        UUID requestId,
        ProcessingFailedStage failedStage,
        @Size(max = 100) String errorCode,
        String errorMessage,
        Boolean retryable,
        @Size(max = 100) String extractionVersion,
        @Min(0) Integer sectionCount,
        /** READY일 때 AI가 올린 manifest 위치. 있으면 청크를 document_chunk에 저장한다 */
        @Valid ManifestRef manifest
) {
    public record ManifestRef(
            @NotBlank String bucket,
            @NotBlank String key,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String sha256
    ) {
    }

    public enum Status {
        READY,
        FAILED
    }
}
