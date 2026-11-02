package com.weave.global.auth;

import java.util.Arrays;
import java.util.UUID;

/**
 * 요청한 사람. 컨트롤러 메서드 파라미터에 {@code CurrentMember member}로 받으면 {@link CurrentMemberArgumentResolver}가 채운다.
 * 운영에서는 JWT subject와 {@code X-Company-Id}로 선택한 활성 회사 소속을 검증해 만든다.
 *
 * @param userId          app_user.user_id (local 개발용 헤더에 X-Dev-User-Id가 없으면 null)
 * @param companyId       company_member.company_id
 * @param companyMemberId company_member.company_member_id
 * @param memberRole      company_member.member_role (ADMIN / PM / MEMBER)
 */
public record CurrentMember(UUID userId, UUID companyId, UUID companyMemberId, CompanyRole memberRole) {

    public boolean hasAnyRole(CompanyRole... roles) {
        return Arrays.asList(roles).contains(memberRole);
    }
}
