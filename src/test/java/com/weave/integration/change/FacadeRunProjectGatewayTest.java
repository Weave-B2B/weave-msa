package com.weave.integration.change;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.repository.DocumentVersionRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FacadeRunProjectGatewayTest {
    private final ProjectFacade projects = mock(ProjectFacade.class);
    private final DocumentVersionRepository versions = mock(DocumentVersionRepository.class);
    private final FacadeRunProjectGateway gateway = new FacadeRunProjectGateway(projects, versions);
    private final UUID project = UUID.randomUUID();

    @Test
    void workbookQueryIsScopedToProjectAndCurrentApprovedStoredVersion() {
        var version = mock(DocumentVersion.class);
        var file = mock(FileObject.class);
        UUID id = UUID.randomUUID();
        when(version.getDocumentVersionId()).thenReturn(id);
        when(version.getFileObject()).thenReturn(file);
        when(file.getSha256()).thenReturn("a".repeat(64));
        when(versions.findImpactWorkbooks(project, DocumentType.IMPACT_WORKBOOK,
                DocumentApprovalStatus.APPROVED, ProcessingStatus.STORED, BusinessTime.today(),
                PageRequest.of(0, 1))).thenReturn(List.of(version));

        var result = gateway.findCurrentImpactWorkbook(project).orElseThrow();

        assertThat(result.documentVersionId()).isEqualTo(id);
        assertThat(result.sha256()).isEqualTo("a".repeat(64));
        verify(versions).findImpactWorkbooks(project, DocumentType.IMPACT_WORKBOOK,
                DocumentApprovalStatus.APPROVED, ProcessingStatus.STORED, BusinessTime.today(),
                PageRequest.of(0, 1));
    }

    @Test
    void missingWorkbookRemainsEmpty() {
        assertThat(gateway.findCurrentImpactWorkbook(project)).isEmpty();
    }

    @Test
    void workbookValidationKeepsOriginalFacadeContract() {
        UUID version = UUID.randomUUID();
        gateway.assertImpactWorkbookCurrent(project, version, "hash");
        verify(projects).assertImpactWorkbookCurrent(project, version, "hash");
    }
}
