package com.weave.integration.change;

import com.weave.project.dto.ImpactWorkbookReference;
import com.weave.project.facade.ProjectFacade;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FacadeRunProjectGatewayTest {
    private final ProjectFacade projects = mock(ProjectFacade.class);
    private final FacadeRunProjectGateway gateway = new FacadeRunProjectGateway(projects);
    private final UUID project = UUID.randomUUID();

    @Test
    void workbookQueryIsScopedToProjectAndCurrentApprovedStoredVersion() {
        UUID id = UUID.randomUUID();
        when(projects.findCurrentImpactWorkbook(project))
                .thenReturn(java.util.Optional.of(new ImpactWorkbookReference(id, "a".repeat(64))));

        var result = gateway.findCurrentImpactWorkbook(project).orElseThrow();

        assertThat(result.documentVersionId()).isEqualTo(id);
        assertThat(result.sha256()).isEqualTo("a".repeat(64));
        verify(projects).findCurrentImpactWorkbook(project);
    }

    @Test
    void missingWorkbookRemainsEmpty() {
        when(projects.findCurrentImpactWorkbook(project)).thenReturn(java.util.Optional.empty());
        assertThat(gateway.findCurrentImpactWorkbook(project)).isEmpty();
    }

    @Test
    void workbookValidationKeepsOriginalFacadeContract() {
        UUID version = UUID.randomUUID();
        gateway.assertImpactWorkbookCurrent(project, version, "hash");
        verify(projects).assertImpactWorkbookCurrent(project, version, "hash");
    }
}
