package com.weave.identity.internal.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.UUID;

public record MemberSummariesRequest(@NotEmpty List<UUID> companyMemberIds) {}
