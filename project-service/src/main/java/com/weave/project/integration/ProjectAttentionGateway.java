package com.weave.project.integration;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.ProjectHomeAttention;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProjectAttentionGateway {
    List<ProjectHomeAttention.Request> read(Collection<UUID> accessibleProjectIds, CurrentMember actor);
}
