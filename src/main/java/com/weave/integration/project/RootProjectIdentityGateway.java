package com.weave.integration.project;

import com.weave.common.facade.CommonFacade;
import com.weave.project.integration.ProjectIdentityGateway;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
@RequiredArgsConstructor
public class RootProjectIdentityGateway implements ProjectIdentityGateway {
    private final CommonFacade commonFacade;
    public void assertProjectAccess(UUID member, UUID project) { commonFacade.assertProjectAccess(member, project); }
    public UUID addProjectMember(UUID company, UUID project, UUID member, ProjectRole role, UUID addedBy) {
        return commonFacade.addProjectMember(company, project, member,
                com.weave.common.dto.ProjectRole.valueOf(role.name()), addedBy);
    }
    public Optional<ProjectRole> getProjectRole(UUID p, UUID m) {
        return commonFacade.getProjectRole(p, m).map(r -> ProjectRole.valueOf(r.name()));
    }
    public Set<UUID> getProjectIdsOf(UUID m) { return commonFacade.getProjectIdsOf(m); }
    public Map<UUID,List<MemberSummary>> getProjectManagers(Collection<UUID> ids) {
        Map<UUID,List<com.weave.common.dto.MemberSummary>> source = commonFacade.getProjectManagers(ids);
        Map<UUID,List<MemberSummary>> result = new LinkedHashMap<>();
        source.forEach((id, values) -> result.put(id, values.stream().map(v -> new MemberSummary(v.companyMemberId(), v.memberName(), v.memberEmail())).toList()));
        return result;
    }
    public void recordAudit(AuditRecord r) {
        commonFacade.recordAudit(new com.weave.common.dto.AuditRecord(r.companyId(), r.projectId(), r.targetType(), r.targetId(), r.action(), r.changedBy(), r.before(), r.after(), r.reason(), r.occurredAt()));
    }
}
