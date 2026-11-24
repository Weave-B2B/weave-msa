package com.weave.integration.change;

import com.weave.project.dto.ChunkView;
import com.weave.project.dto.BaselineSummary;
import com.weave.project.dto.ProjectMembershipContext;
import com.weave.project.facade.ProjectFacade;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FacadeScopeProjectGatewayTest {
    private final ProjectFacade project = mock(ProjectFacade.class);
    private final FacadeScopeProjectGateway gateway = new FacadeScopeProjectGateway(project);

    @Test
    void chunkMappingPreservesEvidenceLocationAndBaselineMembership() {
        var id = UUID.randomUUID();
        var missing = UUID.randomUUID();
        var baselines = Set.of(UUID.randomUUID(), UUID.randomUUID());
        var chunk = new ChunkView(id, "계약 원문", 3, "section-2", 12, 17,
                UUID.randomUUID(), 4, UUID.randomUUID(), "계약서", "CONTRACT", baselines);
        when(project.getChunks(List.of(id, missing))).thenReturn(Map.of(id, chunk));

        var chunks = gateway.getChunks(List.of(id, missing));
        var result = chunks.get(id);

        assertThat(chunks).containsOnlyKeys(id);
        assertThat(result).isEqualTo(new com.weave.scope.integration.ScopeProjectGateway.ChunkView(
                id, chunk.chunkText(), 3, "section-2", 12, 17, chunk.documentVersionId(), 4,
                chunk.documentId(), "계약서", "CONTRACT", baselines));
        verify(project).getChunks(List.of(id, missing));
    }

    @Test
    void missingProjectAndUndatedBaselineKeepTheirMeaning() {
        var id = UUID.randomUUID();
        assertThat(gateway.findMembershipContext(id)).isEmpty();
        when(project.getBaselineSummary(id)).thenReturn(new BaselineSummary(id, null));
        assertThat(gateway.getBaselineSummary(id).baselineEffectiveDate()).isNull();

        var company = UUID.randomUUID();
        when(project.findMembershipContext(id)).thenReturn(Optional.of(new ProjectMembershipContext(id, company)));
        assertThat(gateway.findMembershipContext(id).orElseThrow().companyId()).isEqualTo(company);
    }

    @Test
    void chunkFallbackUsesVersionSectionAndPageWithoutChangingLookup() {
        var version = UUID.randomUUID();
        var chunk = UUID.randomUUID();
        when(project.findChunk(version, "section", 2)).thenReturn(Optional.of(chunk));
        assertThat(gateway.findChunk(version, "section", 2)).contains(chunk);
        verify(project).findChunk(version, "section", 2);
    }
}
