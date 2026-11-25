package com.weave.global.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** JWT 현재 사용자: 토큰의 sub·sid와 X-Company-Id로 세션·멤버십을 조회해 CurrentMember를 만든다. */
class JwtMemberProviderTest {

    private final MemberLookup lookup = mock(MemberLookup.class);
    private final JwtMemberProvider provider = new JwtMemberProvider(lookup);
    private final UUID user = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();
    private final UUID company = UUID.randomUUID();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("활성 구성원이면 CurrentMember를 만든다")
    void activeMemberBecomesCurrentMember() {
        authenticate();
        UUID member = UUID.randomUUID();
        when(lookup.find(user, session, company)).thenReturn(new MemberLookup.MemberLookupResult(member, CompanyRole.PM));

        CurrentMember current = provider.resolve(request(company.toString())).orElseThrow();

        assertThat(current).isEqualTo(new CurrentMember(user, company, member, CompanyRole.PM));
    }

    @Test
    @DisplayName("세션이 끝났으면 401")
    void inactiveSessionIsUnauthorized() {
        authenticate();
        when(lookup.find(user, session, company)).thenReturn(MemberLookup.MemberLookupResult.inactiveSession());

        assertErrorCode(company.toString(), GlobalErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("회사 구성원이 아니면 403")
    void notMemberIsForbidden() {
        authenticate();
        when(lookup.find(user, session, company)).thenReturn(MemberLookup.MemberLookupResult.notMember());

        assertErrorCode(company.toString(), GlobalErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("X-Company-Id가 없으면 400")
    void missingCompanyHeaderIsBadRequest() {
        authenticate();

        assertErrorCode(null, GlobalErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("X-Company-Id가 UUID가 아니면 400")
    void invalidCompanyHeaderIsBadRequest() {
        authenticate();

        assertErrorCode("bad", GlobalErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("JWT 인증이 없으면 빈 결과")
    void emptyWithoutJwtAuthentication() {
        assertThat(provider.resolve(request(company.toString()))).isEmpty();
    }

    private void assertErrorCode(String companyHeader, GlobalErrorCode expected) {
        assertThatThrownBy(() -> provider.resolve(request(companyHeader)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }

    private void authenticate() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .subject(user.toString())
                .claim("sid", session.toString())
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of(), user.toString()));
    }

    private MockHttpServletRequest request(String companyHeader) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (companyHeader != null) {
            request.addHeader(JwtMemberProvider.COMPANY_ID_HEADER, companyHeader);
        }
        return request;
    }
}
