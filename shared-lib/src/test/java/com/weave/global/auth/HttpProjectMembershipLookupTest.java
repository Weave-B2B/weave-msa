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
    private int internalStatus = 400;                 // 예전 identity: WRITE 권한 확인을 모름
    private String internalResponse = "";
    private String internalBody;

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

    @Test void internalServiceCallWithoutBearerAsksIdentityByMember() throws Exception {
        var lookup = lookup(profile("PM", "ACTIVE"));
        internalStatus = 204;
        lookup.assertNotReadOnly(member, project, internalRequest());
        assertTrue(internalBody.contains("\"permission\":\"WRITE\"") && internalBody.contains(member.toString())
                && internalBody.contains(project.toString()));
        assertNull(authorization);                    // 사용자 토큰을 만들어 보내지 않는다

        internalStatus = 403;
        internalResponse = "{\"code\":\"COMMON_PROJECT_READ_ONLY\",\"message\":\"읽기 전용\",\"retryable\":false}";
        var error = assertThrows(BusinessException.class, () -> lookup.assertNotReadOnly(member, project, internalRequest()));
        assertEquals("COMMON_PROJECT_READ_ONLY", error.getErrorCode().getCode());
    }

    @Test void backgroundWorkWithoutRequestAsksIdentityByMember() throws Exception {
        var lookup = lookup(profile("PM", "ACTIVE"));
        internalStatus = 204;
        lookup.assertNotReadOnly(member, project);   // RequestContextHolder 없음
        assertTrue(internalBody.contains("\"permission\":\"WRITE\""));
    }

    @Test void publicRequestWithoutBearerStillRejectedEvenWithInternalLookingHeader() throws Exception {
        var lookup = lookup(profile("PM", "ACTIVE"));
        var request = new MockHttpServletRequest("POST", "/api/v1/projects/" + project + "/proposals");
        request.addHeader("X-Internal-Token", "anything");
        var error = assertThrows(BusinessException.class, () -> lookup.assertNotReadOnly(member, project, request));
        assertEquals(GlobalErrorCode.UNAUTHORIZED, error.getErrorCode());
        assertEquals(0, calls.get());
    }

    private MockHttpServletRequest internalRequest() {
        var request = new MockHttpServletRequest("POST", "/internal/v1/runs/" + UUID.randomUUID() + "/final-review-decisions");
        request.addHeader("X-Internal-Token", "internal-token");
        return request;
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
            if ("/internal/v1/auth/project-permissions/check".equals(exchange.getRequestURI().getPath())) {
                internalBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                byte[] bytes = internalResponse.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(internalStatus, bytes.length == 0 ? -1 : bytes.length);
                try (var out = exchange.getResponseBody()) { out.write(bytes); }
                return;
            }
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
