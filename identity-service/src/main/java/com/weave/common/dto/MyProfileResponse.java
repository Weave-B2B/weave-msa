package com.weave.common.dto;

import java.util.List;

/** G-07: 로그인한 사용자의 기본 정보와 회사·프로젝트별 소속 및 역할. */
public record MyProfileResponse(
        GoogleLoginResponse.UserInfo user,
        List<GoogleLoginResponse.CompanyMembershipInfo> companies
) { }
