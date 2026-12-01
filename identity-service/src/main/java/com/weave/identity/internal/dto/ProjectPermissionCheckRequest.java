package com.weave.identity.internal.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ProjectPermissionCheckRequest(@NotNull UUID companyMemberId, UUID projectId,
                                            @NotNull String permission) {
}
