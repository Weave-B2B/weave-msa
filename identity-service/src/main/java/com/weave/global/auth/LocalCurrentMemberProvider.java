package com.weave.global.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * local 프로필의 요청 사용자: JWT(Authorization: Bearer)가 있으면 JWT로, 없으면 개발용 헤더(X-Dev-*)로 정한다.
 * 프론트는 Google 로그인 후 JWT + X-Company-Id로 호출하고, Postman 등은 개발용 헤더를 계속 쓸 수 있다.
 */
@Component
@Primary
@Profile("local")
public class LocalCurrentMemberProvider implements CurrentMemberProvider {

    private final JwtCurrentMemberProvider jwtProvider;
    private final DevHeaderCurrentMemberProvider devHeaderProvider;

    public LocalCurrentMemberProvider(JwtCurrentMemberProvider jwtProvider,
                                      DevHeaderCurrentMemberProvider devHeaderProvider) {
        this.jwtProvider = jwtProvider;
        this.devHeaderProvider = devHeaderProvider;
    }

    @Override
    public Optional<CurrentMember> resolve(HttpServletRequest request) {
        Optional<CurrentMember> fromJwt = jwtProvider.resolve(request);
        return fromJwt.isPresent() ? fromJwt : devHeaderProvider.resolve(request);
    }
}
