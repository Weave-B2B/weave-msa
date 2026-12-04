package com.weave.mail.integration;

import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.project.base-url:}'.length() > 0")
public class HttpMailAttachmentStore implements MailAttachmentStore {
    private final InternalApiClient client;

    public HttpMailAttachmentStore(@Value("${app.project.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.project.attachment-timeout:30s}") Duration timeout) {
        // 파일 내용을 보내므로 일반 내부 호출보다 시간을 길게 둔다
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout, GlobalErrorCode.SERVICE_UNAVAILABLE);
    }

    @Override
    public UUID store(UUID projectId, UUID createdBy, String filename, String mimeType, byte[] content) {
        return client.post("/internal/v1/projects/{id}/mail-attachments",
                new Attachment(createdBy, filename, mimeType, Base64.getEncoder().encodeToString(content)),
                Stored.class, projectId).fileObjectId();
    }

    record Attachment(UUID createdBy, String filename, String mimeType, String contentBase64) {}

    record Stored(UUID fileObjectId) {}
}
