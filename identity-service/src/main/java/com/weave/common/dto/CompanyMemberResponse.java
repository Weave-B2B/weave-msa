package com.weave.common.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CompanyMemberResponse(
        UUID companyMemberId,
        UUID companyId,
        String companyName,
        UUID userId,
        String memberName,
        String memberEmail,
        String memberRole,
        String memberStatus,
        Boolean canApprove,
        OffsetDateTime createdAt
) { }
