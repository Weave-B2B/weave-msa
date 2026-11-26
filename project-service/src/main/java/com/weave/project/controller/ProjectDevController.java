package com.weave.project.controller;

import com.weave.project.dto.IngestResultRequest;
import com.weave.project.dto.ProcessingStatusResponse;
import com.weave.project.service.DocumentProcessingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 개발용 API (local 프로필 전용) — AI 서버 없이 색인 결과를 흉내 낸다.
 * SQS 수신부가 생기면 같은 처리 로직(DocumentProcessingService.applyIngestResult)을 쓴다.
 */
@Profile("local")
@RestController
@RequestMapping("/dev")
@RequiredArgsConstructor
public class ProjectDevController {

    private final DocumentProcessingService processingService;

    /** DEV-01 색인 결과 흉내 내기 */
    @PostMapping("/document-versions/{documentVersionId}/ingest-result")
    public ProcessingStatusResponse ingestResult(@PathVariable UUID documentVersionId,
                                                 @Valid @RequestBody IngestResultRequest request) {
        return processingService.applyIngestResult(documentVersionId, request);
    }

    /** DEV-02 처리 중(PENDING)인 문서의 색인 요청을 AI 서버로 다시 보낸다 */
    @PostMapping("/document-versions/ingest-requests/resend-pending")
    public List<UUID> resendPendingIngests() {
        return processingService.resendPendingIngests();
    }

    /** DEV-03 실패(FAILED)한 문서를 새 요청 ID로 다시 색인 요청한다 */
    @PostMapping("/document-versions/ingest-requests/retry-failed")
    public List<UUID> retryFailedIngests() {
        return processingService.retryFailedIngests();
    }
}
