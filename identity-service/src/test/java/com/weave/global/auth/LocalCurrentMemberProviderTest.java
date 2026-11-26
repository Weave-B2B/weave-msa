package com.weave.global.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class LocalCurrentMemberProviderTest {

    private final JwtCurrentMemberProvider jwtProvider = mock(JwtCurrentMemberProvider.class);
    private final DevHeaderCurrentMemberProvider devHeaderProvider = mock(DevHeaderCurrentMemberProvider.class);
    private final LocalCurrentMemberProvider provider = new LocalCurrentMemberProvider(jwtProvider, devHeaderProvider);

    @Test
    void usesTheJwtMemberWhenTheRequestIsAuthenticated() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        CurrentMember fromJwt = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.ADMIN);
        when(jwtProvider.resolve(request)).thenReturn(Optional.of(fromJwt));

        assertEquals(fromJwt, provider.resolve(request).orElseThrow());
        verify(devHeaderProvider, never()).resolve(request);
    }

    @Test
    void fallsBackToDevelopmentHeadersWithoutJwt() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        CurrentMember fromHeaders = new CurrentMember(null, UUID.randomUUID(), UUID.randomUUID(), CompanyRole.PM);
        when(jwtProvider.resolve(request)).thenReturn(Optional.empty());
        when(devHeaderProvider.resolve(request)).thenReturn(Optional.of(fromHeaders));

        assertEquals(fromHeaders, provider.resolve(request).orElseThrow());
    }
}
