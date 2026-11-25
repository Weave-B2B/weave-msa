package com.weave.common.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** G-08~G-10: 프로젝트 구성원 응답 DTO. */
public record ProjectMemberResponse(
        UUID projectMemberId,
        UUID projectId,
        UUID companyMemberId,
        UUID userId,
        String memberName,
        String memberEmail,
        String companyMemberRole,
        String memberStatus,
        String projectRole,
        OffsetDateTime createdAt
) { }
