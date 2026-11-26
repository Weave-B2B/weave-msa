package com.weave.common.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 내 이메일로 온 워크스페이스 초대 (company_member.member_status = INVITED) */
public record InvitationResponse(
        UUID companyMemberId,
        UUID companyId,
        String companyName,
        String memberName,
        String memberEmail,
        String memberRole,
        Boolean canApprove,
        OffsetDateTime invitedAt
) {
}
