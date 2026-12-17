package com.weave.change.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class HttpChangeIdentityGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test @DisplayName("프로젝트 접근 권한을 ACCESS로 보낸다")
    void assertsProjectAccess() throws Exception { start(204, ""); gateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()); assertTrue(body.get().contains("ACCESS")); }

    @Test @DisplayName("승인 권한을 APPROVE로 보낸다")
    void assertsCanApprove() throws Exception { start(204, ""); gateway().assertCanApprove(UUID.randomUUID(), UUID.randomUUID()); assertTrue(body.get().contains("APPROVE")); }

    @Test @DisplayName("원가 보기 권한을 COST_READ로 보낸다")
    void assertsCanReadCost() throws Exception { start(204, ""); gateway().assertCanReadCost(UUID.randomUUID(), UUID.randomUUID()); assertTrue(body.get().contains("COST_READ")); }

    @ParameterizedTest(name = "{0}") @MethodSource("actions") @DisplayName("변경 요청 권한 action을 보낸다")
    void assertsChangeRequestPermission(ChangeIdentityGateway.ChangeRequestAction action) throws Exception { start(204, ""); gateway().assertChangeRequestPermission(UUID.randomUUID(), UUID.randomUUID(), action); assertTrue(body.get().contains("\"action\":\"" + action + "\"")); }
    static Stream<Arguments> actions() { return Stream.of(arguments(ChangeIdentityGateway.ChangeRequestAction.READ), arguments(ChangeIdentityGateway.ChangeRequestAction.CREATE), arguments(ChangeIdentityGateway.ChangeRequestAction.UPDATE), arguments(ChangeIdentityGateway.ChangeRequestAction.ASSIGN), arguments(ChangeIdentityGateway.ChangeRequestAction.ANALYZE)); }

    @Test @DisplayName("담당자 검증 본문을 보낸다")
    void validatesAssignee() throws Exception { start(204, ""); gateway().validateAssignee(UUID.randomUUID(), UUID.randomUUID()); assertTrue(body.get().contains("assigneeMemberId")); }

    @Test @DisplayName("감사 기록을 ISO 시간으로 보낸다")
    void recordsAudit() throws Exception { start(204, ""); gateway().recordAudit(new ChangeIdentityGateway.AuditRecord(UUID.randomUUID(), UUID.randomUUID(), "CHANGE", UUID.randomUUID(), "UPDATED", UUID.randomUUID(), Map.of(), Map.of(), "r", OffsetDateTime.now())); assertTrue(body.get().contains("T")); }

    @Test @DisplayName("회원 프로젝트 목록을 identity의 project-ids 경로에서 조회한다")
    void getsProjectIdsFromIdentityContract() throws Exception {
        UUID member = UUID.randomUUID();
        UUID project = UUID.randomUUID();
        start(200, "[\"" + project + "\"]");
        assertEquals(java.util.Set.of(project), gateway().getProjectIdsOf(member));
        assertEquals("/internal/v1/auth/members/" + member + "/project-ids", path.get());
    }

    @Test @DisplayName("회원 가입 시각을 identity의 joined-at 경로에서 조회한다")
    void getsJoinedAtFromIdentityContract() throws Exception {
        UUID member = UUID.randomUUID();
        start(200, "{\"joinedAt\":\"2026-11-01T09:00:00Z\"}");
        assertEquals(OffsetDateTime.parse("2026-11-01T09:00:00Z").toInstant(), gateway().getMemberJoinedAt(member).toInstant());
        assertEquals("/internal/v1/auth/members/" + member + "/joined-at", path.get());
    }

    @Test @DisplayName("원격 403을 그대로 전달한다")
    void mapsForbidden() throws Exception { start(403, "{\"code\":\"GLOBAL_FORBIDDEN\",\"message\":\"m\",\"retryable\":false}"); BusinessException error = assertThrows(BusinessException.class, () -> gateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID())); assertEquals("GLOBAL_FORBIDDEN", error.getErrorCode().getCode()); }

    @Test @DisplayName("원격 500을 외부 미연결로 변환한다")
    void mapsServerError() throws Exception { start(500, ""); BusinessException error = assertThrows(BusinessException.class, () -> gateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID())); assertEquals("CR_EXTERNAL_NOT_CONNECTED", error.getErrorCode().getCode()); }

    @Test @DisplayName("기존 프로필 응답으로 VIEWER의 간접 변경 경로도 차단한다")
    void deniesViewerUsingExistingProfileContract() throws Exception {
        UUID member = UUID.randomUUID(), project = UUID.randomUUID();
        start(200, "{\"companies\":[{\"companyMemberId\":\"" + member
                + "\",\"memberStatus\":\"ACTIVE\",\"projects\":[{\"projectId\":\"" + project
                + "\",\"projectRole\":\"VIEWER\"}]}]}");
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer user-token");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> gateway().assertProjectNotReadOnly(member, project));
            assertEquals("COMMON_PROJECT_READ_ONLY", error.getErrorCode().getCode());
            assertEquals("/api/v1/users/me", path.get());
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    private HttpChangeIdentityGateway gateway() { return new HttpChangeIdentityGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, Duration.ofSeconds(5)); }
    private void start(int status, String response) throws Exception { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", exchange -> { path.set(exchange.getRequestURI().getPath()); body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); byte[] bytes = response.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }); server.start(); }
}
