package com.weave.project.integration;

import com.weave.global.exception.BusinessException;
import com.weave.project.exception.ProjectErrorCode;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Fallback;

@Component
@Fallback
public class NotConnectedProjectIdentityGateway implements ProjectIdentityGateway {
    private BusinessException unavailable() { return new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED); }
    public void assertProjectAccess(UUID a, UUID b) { throw unavailable(); }
    public UUID addProjectMember(UUID a, UUID b, UUID c, ProjectRole d, UUID e) { throw unavailable(); }
    public Optional<ProjectRole> getProjectRole(UUID a, UUID b) { throw unavailable(); }
    public Set<UUID> getProjectIdsOf(UUID a) { throw unavailable(); }
    public Map<UUID,List<MemberSummary>> getProjectManagers(Collection<UUID> a) { throw unavailable(); }
    public Map<UUID, MemberSummary> getMemberSummaries(Collection<UUID> a) { throw unavailable(); }
    public void recordAudit(AuditRecord a) { throw unavailable(); }
    public void assertChangeRequestPermission(UUID a, UUID b, String c) { throw unavailable(); }
}
