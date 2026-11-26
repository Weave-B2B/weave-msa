package com.weave.identity.internal.dto;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
public record AssigneeValidationRequest(@NotNull UUID projectId, @NotNull UUID assigneeMemberId) {}
