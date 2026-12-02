package com.weave.project.service;

import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class DocumentProcessingStopTest {
    private final UUID memberId = UUID.randomUUID();
    private DocumentVersion pendingVersion() {
        Project project = Project.create(UUID.randomUUID(), "모노마켓", "모노마켓 구축", ContractType.FIXED_PRICE, null, null,
                "KRW", memberId);
        Document document = Document.create(project, "요구사항 정의서", DocumentType.FUNCTIONAL_SPEC, "FSP-001", memberId);
        return DocumentVersion.create(document, mock(FileObject.class), 1, DocumentApprovalStatus.DRAFT, null, memberId);
    }
    @Test
    @DisplayName("대기 중인 색인을 중단하면 다시 색인할 수 있는 실패가 되고 이전 요청 결과는 무시된다")
    void stoppingPendingProcessingMakesItRetryableAndInvalidatesPreviousRequest() {
        DocumentVersion version = pendingVersion();
        UUID previousRequestId = version.getExtractionRequestId();
        assertTrue(version.isProcessingPending());
        assertFalse(version.isRetryable());
        version.stopProcessing();
        assertEquals(ProcessingStatus.FAILED, version.getExtractionStatus());
        assertEquals(DocumentVersion.STOPPED_ERROR_CODE, version.getExtractionErrorCode());
        assertTrue(version.isRetryable());
        assertFalse(version.isLatestRequest(previousRequestId));
    }
}
