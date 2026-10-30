package com.weave.common.dto;

import jakarta.validation.constraints.Size;

/** Optional fields are updated only when non-null. */
public record CompanyMemberUpdateRequest(
        @Size(min = 1, max = 30) String memberRole,
        Boolean canApprove,
        @Size(min = 1, max = 30) String memberStatus
) { }
