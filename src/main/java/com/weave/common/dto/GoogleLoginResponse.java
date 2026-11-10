package com.weave.common.dto;

import java.util.List;
import java.util.UUID;

/** 로그인 직후 프론트엔드가 앱 초기화에 필요한 최소 정보를 담는다. */
public record GoogleLoginResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        UserInfo user,
        List<CompanyMembershipInfo> companies
) {
    public record UserInfo(
            UUID userId,
            String name,
            String email
    ) {
    }

    public record CompanyMembershipInfo(
            UUID companyId,
            String companyName,
            UUID companyMemberId,
            String memberName,
            String memberEmail,
            String memberRole,
            String memberStatus,
            Boolean canApprove,
            List<ProjectMembershipInfo> projects
    ) {
    }

    public record ProjectMembershipInfo(
            UUID projectId,
            String projectRole
    ) {
    }
}
