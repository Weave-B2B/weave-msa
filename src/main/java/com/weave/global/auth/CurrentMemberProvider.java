package com.weave.global.auth;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

/**
 * 요청에서 {@link CurrentMember}를 만드는 방법.
 * 지금은 local 전용 {@link DevHeaderCurrentMemberProvider}만 있고, 로그인 완성 후 토큰 기반 구현으로 바꾼다.
 */
public interface CurrentMemberProvider {

    /** 인증 정보가 없으면 empty (→ 401 GLOBAL_UNAUTHORIZED) */
    Optional<CurrentMember> resolve(HttpServletRequest request);
}
