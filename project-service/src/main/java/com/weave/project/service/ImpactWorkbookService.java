package com.weave.project.service;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.repository.DocumentVersionRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Agent 3 전용 구조화 입력 원본. 계약 청크·기준선·벡터 검색 경로를 사용하지 않는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ImpactWorkbookService {
    private final DocumentVersionRepository versions;

    public record Source(UUID projectId, UUID documentId, UUID documentVersionId, int version,
                         String title, String objectKey, String sha256, String mimeType, long sizeBytes) {}
    public record Current(Source workbook) {}

    public Current current(UUID projectId) {
        var list = versions.findImpactWorkbooks(projectId, DocumentType.IMPACT_WORKBOOK,
                DocumentApprovalStatus.APPROVED, ProcessingStatus.STORED, BusinessTime.today(), PageRequest.of(0, 1));
        if (list.isEmpty()) return new Current(null);
        var v = list.getFirst();
        var f = v.getFileObject();
        return new Current(new Source(projectId, v.getDocument().getDocumentId(), v.getDocumentVersionId(),
                v.getDocumentVersionNo(), v.getDocument().getDocumentTitle(), f.getObjectKey(), f.getSha256(),
                f.getMimeType(), f.getSizeBytes()));
    }
}
