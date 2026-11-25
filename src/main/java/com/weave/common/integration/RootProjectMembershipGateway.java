package com.weave.common.integration;

import com.weave.project.facade.ProjectFacade;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** 루트 모놀리스에서 기존 ProjectFacade 직접 호출 동작을 유지할 때 사용하는 구현이다. */
@Component
@Primary
@RequiredArgsConstructor
public class RootProjectMembershipGateway implements ProjectMembershipGateway {
    private final ProjectFacade projectFacade;

    @Override
    public Optional<UUID> findCompanyId(UUID projectId) {
        return projectFacade.findMembershipContext(projectId).map(context -> context.companyId());
    }
}
