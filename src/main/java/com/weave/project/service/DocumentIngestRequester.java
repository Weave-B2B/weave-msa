package com.weave.project.service;

import com.weave.project.dto.DocumentIngestRequestedEvent;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** 문서 버전의 최신 요청 ID로 색인 요청 이벤트(A-MQ-01)를 발행한다 */
@Component
@RequiredArgsConstructor
public class DocumentIngestRequester {

    private final ApplicationEventPublisher eventPublisher;

    public void request(DocumentVersion version) {
        if (version.getDocument().getDocumentType().isImpactOnly()) return;
        Project project = version.getDocument().getProject();
        FileObject file = version.getFileObject();
        eventPublisher.publishEvent(new DocumentIngestRequestedEvent(
                version.getExtractionRequestId(),
                project.getCompanyId(),
                project.getProjectId(),
                version.getDocument().getDocumentId(),
                version.getDocumentVersionId(),
                file.getFileObjectId(),
                file.getObjectKey(),
                file.getMimeType()));
    }
}
