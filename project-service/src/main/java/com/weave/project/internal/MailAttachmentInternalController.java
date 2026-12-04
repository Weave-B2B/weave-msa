package com.weave.project.internal;

import com.weave.project.service.MailAttachmentService;
import java.util.Base64;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 메일 자동 수집(change-service)이 첨부파일을 문서함에 저장하는 창구 (#62) */
@RestController
@RequestMapping("/internal/v1/projects")
@RequiredArgsConstructor
public class MailAttachmentInternalController {
    private final MailAttachmentService mailAttachmentService;

    @PostMapping("/{projectId}/mail-attachments")
    public Stored store(@PathVariable UUID projectId, @RequestBody Attachment body) {
        byte[] content = body.contentBase64() == null ? null : Base64.getDecoder().decode(body.contentBase64());
        return new Stored(mailAttachmentService.store(projectId, body.createdBy(), body.filename(), body.mimeType(),
                content));
    }

    public record Attachment(UUID createdBy, String filename, String mimeType, String contentBase64) {}

    public record Stored(UUID fileObjectId) {}
}
