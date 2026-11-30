package com.weave.scope.integration;

import com.weave.scope.exception.ScopeErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedScopeProjectGateway implements ScopeProjectGateway {
    private BusinessException unavailable() { return new BusinessException(ScopeErrorCode.EXTERNAL_NOT_CONNECTED); }
    public Map<UUID, ChunkView> getChunks(Collection<UUID> ids) { throw unavailable(); }
    public Optional<UUID> findChunk(UUID version, String ref, Integer page) { throw unavailable(); }
    public BaselineSummary getBaselineSummary(UUID id) { throw unavailable(); }
    public UUID getCurrentBaselineId(UUID id) { throw unavailable(); }
    public Optional<ProjectMembershipContext> findMembershipContext(UUID id) { throw unavailable(); }
}
