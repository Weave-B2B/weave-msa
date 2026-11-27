package com.weave.identity.internal.dto;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
public record ChangeRequestPermissionRequest(@NotNull UUID companyMemberId, @NotNull UUID projectId, @NotNull String action) {}
