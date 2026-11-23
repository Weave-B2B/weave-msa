package com.weave.global.auth;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

/**
 * 요청에서 {@link CurrentMember}를 만드는 방법.
 * local에서는 개발용 헤더 구현을, 그 외 프로필에서는 JWT subject와 활성 회사 소속을 검증하는 구현을 사용한다.
 */
public interface CurrentMemberProvider {

    /** 인증 정보가 없으면 empty (→ 401 GLOBAL_UNAUTHORIZED) */
    Optional<CurrentMember> resolve(HttpServletRequest request);
}
