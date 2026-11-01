package com.weave.global.auth;

import java.util.Arrays;
import java.util.UUID;

/**
 * 요청한 사람. 컨트롤러 메서드 파라미터에 {@code CurrentMember member}로 받으면 {@link CurrentMemberArgumentResolver}가 채운다.
 * 지금은 local 프로필의 개발용 헤더로 만들고, 로그인이 완성되면 G파트가 토큰 기반 {@link CurrentMemberProvider}로 교체한다.
 */
public record CurrentMember(UUID companyId, UUID companyMemberId, CompanyRole companyRole) {

    public boolean hasAnyRole(CompanyRole... roles) {
        return Arrays.asList(roles).contains(companyRole);
    }
}
