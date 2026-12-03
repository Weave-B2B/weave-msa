package com.weave.global.auth;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class HttpProjectMembershipLookupTest {
    private final UUID member = UUID.randomUUID();
    private final UUID project = UUID.randomUUID();
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private int status = 200;
    private String response;
    private String authorization;

    @AfterEach void cleanUp() {
        RequestContextHolder.resetRequestAttributes();
        if (server != null) server.stop(0);
    }

    @Test void oldIdentityProfileIsEnoughToDenyViewer() throws Exception {
        var lookup = lookup(profile("VIEWER", "ACTIVE"));
        var error = assertThrows(BusinessException.class,
                () -> lookup.assertNotReadOnly(member, project, request()));
        assertEquals("COMMON_PROJECT_READ_ONLY", error.getErrorCode().getCode());
        assertEquals(403, error.getErrorCode().getStatus().value());
        assertEquals("Bearer test-user-token", authorization);
        assertEquals(1, calls.get());
    }

    @ParameterizedTest @ValueSource(strings = {"PM", "PROJECT_MANAGER", "MEMBER", "APPROVER", "DEVELOPER"})
    void preservesOtherProjectRoles(String role) throws Exception {
        lookup(profile(role, "ACTIVE")).assertNotReadOnly(member, project, request());
    }

    @Test void readsFreshProfileOnNextHttpRequest() throws Exception {
        var lookup = lookup(profile("PM", "ACTIVE"));
        var request = request();
        lookup.assertNotReadOnly(member, project, request);
        lookup.assertNotReadOnly(member, project, request);
        assertEquals(1, calls.get());
        response = profile("VIEWER", "ACTIVE");
        assertThrows(BusinessException.class, () -> lookup.assertNotReadOnly(member, project, request()));
        assertEquals(2, calls.get());
    }

    @Test void contextualGatewayUsesSameRequestCache() throws Exception {
        var lookup = lookup(profile("VIEWER", "ACTIVE"));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request()));
        assertThrows(BusinessException.class, () -> lookup.assertNotReadOnly(member, project));
        assertThrows(BusinessException.class, () -> lookup.assertNotReadOnly(member, project));
        assertEquals(1, calls.get());
    }

    @Test void doesNotTrustAnotherCompanyMemberId() throws Exception {
        var lookup = lookup(profile("PM", "ACTIVE"));
        var error = assertThrows(BusinessException.class,
                () -> lookup.assertNotReadOnly(UUID.randomUUID(), project, request()));
        assertEquals(GlobalErrorCode.FORBIDDEN, error.getErrorCode());
    }

    @Test void inactiveMemberCannotWrite() throws Exception {
        var lookup = lookup(profile("PM", "INACTIVE"));
        var error = assertThrows(BusinessException.class,
                () -> lookup.assertNotReadOnly(member, project, request()));
        assertEquals(GlobalErrorCode.FORBIDDEN, error.getErrorCode());
    }

    @Test void unknownRoleAndMalformedProfileDoNotAllowWrites() throws Exception {
        var lookup = lookup(profile("NEW_UNKNOWN_ROLE", "ACTIVE"));
        for (String body : new String[] {response, "{}", "{\"companies\":null}"}) {
            response = body;
            var error = assertThrows(BusinessException.class,
                    () -> lookup.assertNotReadOnly(member, project, request()));
            assertEquals(GlobalErrorCode.SERVICE_UNAVAILABLE, error.getErrorCode());
        }
    }

    @Test void identityFailureDoesNotAllowWrite() throws Exception {
        var lookup = lookup(""); status = 500;
        var error = assertThrows(BusinessException.class,
                () -> lookup.assertNotReadOnly(member, project, request()));
        assertEquals(GlobalErrorCode.SERVICE_UNAVAILABLE, error.getErrorCode());
    }

    @Test void missingTokenDoesNotFallBackToClientSuppliedRole() throws Exception {
        var lookup = lookup(profile("PM", "ACTIVE"));
        var request = new MockHttpServletRequest();
        request.addHeader("X-Dev-Member-Role", "ADMIN");
        var error = assertThrows(BusinessException.class,
                () -> lookup.assertNotReadOnly(member, project, request));
        assertEquals(GlobalErrorCode.UNAUTHORIZED, error.getErrorCode());
        assertEquals(0, calls.get());
    }

    @Test void noMembershipDoesNotInventAProjectRole() throws Exception {
        var lookup = lookup(profile("PM", "ACTIVE"));
        assertTrue(lookup.findRole(member, UUID.randomUUID(), request()).isEmpty());
    }

    private MockHttpServletRequest request() {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer test-user-token");
        return request;
    }

    private String profile(String role, String memberStatus) {
        return "{\"companies\":[{\"companyMemberId\":\"" + member
                + "\",\"memberStatus\":\"" + memberStatus
                + "\",\"projects\":[{\"projectId\":\"" + project
                + "\",\"projectRole\":\"" + role + "\"}]}]}";
    }

    private HttpProjectMembershipLookup lookup(String body) throws Exception {
        response = body;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            // Emulates an old identity: no new internal permission or endpoint exists.
            boolean existingContract = "GET".equals(exchange.getRequestMethod())
                    && "/api/v1/users/me".equals(exchange.getRequestURI().getPath());
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(existingContract ? status : 400, bytes.length == 0 ? -1 : bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        return new HttpProjectMembershipLookup(new InternalApiClient(
                "http://127.0.0.1:" + server.getAddress().getPort(), "internal-token",
                Duration.ofSeconds(2), GlobalErrorCode.SERVICE_UNAVAILABLE));
    }
}
