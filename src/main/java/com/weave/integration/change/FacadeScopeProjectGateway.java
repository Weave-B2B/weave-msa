package com.weave.integration.change;

import com.weave.project.facade.ProjectFacade;
import com.weave.scope.integration.ScopeProjectGateway;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

/** 루트 앱 전용 연결 계층. 독립 변경 처리 모듈에는 포함하지 않는다. */
@Component
@Primary
@RequiredArgsConstructor
public class FacadeScopeProjectGateway implements ScopeProjectGateway {
    private final ProjectFacade projectFacade;

    @Override
    public Map<UUID, ChunkView> getChunks(Collection<UUID> ids) {
        Map<UUID, ChunkView> result = new LinkedHashMap<>();
        projectFacade.getChunks(ids).forEach((id, chunk) -> result.put(id, new ChunkView(
                chunk.documentChunkId(), chunk.chunkText(), chunk.pageNumber(), chunk.paragraphRef(),
                chunk.startOffset(), chunk.endOffset(), chunk.documentVersionId(), chunk.documentVersionNo(),
                chunk.documentId(), chunk.documentTitle(), chunk.documentType(), chunk.baselineIds())));
        return result;
    }

    @Override
    public Optional<UUID> findChunk(UUID documentVersionId, String paragraphRef, Integer pageNumber) {
        return projectFacade.findChunk(documentVersionId, paragraphRef, pageNumber);
    }

    @Override
    public BaselineSummary getBaselineSummary(UUID baselineId) {
        var summary = projectFacade.getBaselineSummary(baselineId);
        return new BaselineSummary(summary.baselineId(), summary.baselineEffectiveDate());
    }

    @Override
    public Optional<ProjectMembershipContext> findMembershipContext(UUID projectId) {
        return projectFacade.findMembershipContext(projectId)
                .map(project -> new ProjectMembershipContext(project.projectId(), project.companyId()));
    }
}
