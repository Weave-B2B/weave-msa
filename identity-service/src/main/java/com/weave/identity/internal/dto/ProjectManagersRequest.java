package com.weave.identity.internal.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

public record ProjectManagersRequest(@NotNull List<@NotNull UUID> projectIds) {
}
