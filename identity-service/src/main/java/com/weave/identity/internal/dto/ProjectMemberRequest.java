package com.weave.identity.internal.dto;

import com.weave.common.dto.ProjectRole;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ProjectMemberRequest(@NotNull UUID companyId, @NotNull UUID projectId,
                                   @NotNull UUID companyMemberId, @NotNull ProjectRole role,
                                   @NotNull UUID addedBy) {
}
