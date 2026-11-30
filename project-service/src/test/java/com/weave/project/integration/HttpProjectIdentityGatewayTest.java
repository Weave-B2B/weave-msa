package com.weave.project.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class HttpProjectIdentityGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;

    @AfterEach
    void stopServer() { if (server != null) server.stop(0); }

    @Test
    @DisplayName("프로젝트 접근 검증 요청을 계약대로 보내고 204를 처리한다")
    void assertsProjectAccess() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> receivedToken = new AtomicReference<>();
        start(exchange -> capture(exchange, method, path, body, receivedToken, 204, ""));
        UUID member = UUID.randomUUID();
        UUID project = UUID.randomUUID();
        gateway(Duration.ofSeconds(5)).assertProjectAccess(member, project);
        assertEquals("POST", method.get());
        assertEquals("/internal/v1/auth/project-permissions/check", path.get());
        assertTrue(body.get().contains("\"companyMemberId\":\"" + member + "\""));
        assertTrue(body.get().contains("\"projectId\":\"" + project + "\""));
        assertTrue(body.get().contains("\"permission\":\"ACCESS\""));
        assertEquals(token, receivedToken.get());
    }

    @Test
    @DisplayName("프로젝트 구성원을 추가하고 projectMemberId를 반환한다")
    void addsProjectMember() throws IOException {
        AtomicReference<String> body = new AtomicReference<>();
        start(exchange -> capture(exchange, new AtomicReference<>(), new AtomicReference<>(), body, new AtomicReference<>(), 200, "{\"projectMemberId\":\"" + UUID.randomUUID() + "\"}"));
        UUID company = UUID.randomUUID();
        UUID project = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID addedBy = UUID.randomUUID();
        UUID result = gateway(Duration.ofSeconds(5)).addProjectMember(company, project, member, ProjectIdentityGateway.ProjectRole.PM, addedBy);
        assertNotNull(result);
        assertTrue(body.get().contains("\"role\":\"PM\""));
        assertTrue(body.get().contains(company.toString()));
        assertTrue(body.get().contains(project.toString()));
        assertTrue(body.get().contains(member.toString()));
        assertTrue(body.get().contains(addedBy.toString()));
    }

    @Test
    @DisplayName("프로젝트 역할 응답을 PM으로 변환하고 204는 빈 값으로 반환한다")
    void getsProjectRole() throws IOException {
        start(exchange -> respond(exchange, 200, "{\"role\":\"PM\"}"));
        assertEquals(Optional.of(ProjectIdentityGateway.ProjectRole.PM), gateway(Duration.ofSeconds(5)).getProjectRole(UUID.randomUUID(), UUID.randomUUID()));
        server.stop(0);
        server = null;
        start(exchange -> respond(exchange, 204, ""));
        assertTrue(gateway(Duration.ofSeconds(5)).getProjectRole(UUID.randomUUID(), UUID.randomUUID()).isEmpty());
    }

    @Test
    @DisplayName("구성원의 프로젝트 ID 배열을 Set으로 변환한다")
    void getsProjectIdsOf() throws IOException {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        start(exchange -> respond(exchange, 200, "[\"" + first + "\",\"" + second + "\"]"));
        assertEquals(Set.of(first, second), gateway(Duration.ofSeconds(5)).getProjectIdsOf(UUID.randomUUID()));
    }

    @Test
    @DisplayName("프로젝트 관리자 Map을 변환하고 빈 입력은 요청하지 않는다")
    void getsProjectManagers() throws IOException {
        UUID project = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        start(exchange -> respond(exchange, 200, "{\"" + project + "\":[{\"companyMemberId\":\"" + member + "\",\"memberName\":\"Kim\",\"memberEmail\":\"kim@example.com\"}]}"));
        Map<UUID, List<ProjectIdentityGateway.MemberSummary>> result = gateway(Duration.ofSeconds(5)).getProjectManagers(List.of(project));
        assertEquals(member, result.get(project).get(0).companyMemberId());
        assertEquals("Kim", result.get(project).get(0).memberName());
        server.stop(0);
        server = null;
        AtomicReference<Integer> requests = new AtomicReference<>(0);
        HttpProjectIdentityGateway emptyGateway = new HttpProjectIdentityGateway("http://127.0.0.1:1", token, Duration.ofMillis(200));
        assertEquals(Map.of(), emptyGateway.getProjectManagers(List.of()));
        assertEquals(0, requests.get());
    }

    @Test
    @DisplayName("구성원 요약을 등록자 응답 필드로 매핑한다")
    void getsMemberSummaries() throws IOException {
        UUID member = UUID.randomUUID();
        start(exchange -> respond(exchange, 200, "{\"" + member + "\":{\"companyMemberId\":\"" + member
                + "\",\"memberName\":\"Ada\",\"memberEmail\":\"ada@example.com\"}}"));
        Map<UUID, ProjectIdentityGateway.MemberSummary> result = gateway(Duration.ofSeconds(5)).getMemberSummaries(List.of(member));
        assertEquals("Ada", result.get(member).memberName());
        assertEquals("ada@example.com", result.get(member).memberEmail());
    }

    @Test
    @DisplayName("감사 기록을 ISO 시간과 before after Map으로 보낸다")
    void recordsAudit() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        start(exchange -> capture(exchange, method, path, body, new AtomicReference<>(), 204, ""));
        ProjectIdentityGateway.AuditRecord record = new ProjectIdentityGateway.AuditRecord(UUID.randomUUID(), UUID.randomUUID(), "PROJECT", UUID.randomUUID(), "UPDATED", UUID.randomUUID(), Map.of("before", "x"), Map.of("after", "y"), "reason", OffsetDateTime.now());
        gateway(Duration.ofSeconds(5)).recordAudit(record);
        assertEquals("POST", method.get());
        assertEquals("/internal/v1/auth/audits", path.get());
        assertTrue(body.get().contains("\"before\":{\"before\":\"x\"}"));
        assertTrue(body.get().contains("\"after\":{\"after\":\"y\"}"));
        assertTrue(body.get().contains("T"));
    }

    @Test
    @DisplayName("원격 403 업무 오류를 그대로 전달한다")
    void mapsForbidden() throws IOException {
        start(exchange -> respond(exchange, 403, "{\"code\":\"GLOBAL_FORBIDDEN\",\"message\":\"m\",\"retryable\":false}"));
        BusinessException exception = assertThrows(BusinessException.class, () -> gateway(Duration.ofSeconds(5)).assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()));
        assertEquals(403, exception.getErrorCode().getStatus().value());
        assertEquals("GLOBAL_FORBIDDEN", exception.getErrorCode().getCode());
    }

    @Test
    @DisplayName("500과 시간 초과를 외부 미연결로 변환한다")
    void mapsFailures() throws IOException {
        start(exchange -> respond(exchange, 500, ""));
        assertExternalError(() -> gateway(Duration.ofSeconds(5)).assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()));
        server.stop(0);
        server = null;
        start(exchange -> { try { Thread.sleep(1000); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); } });
        assertExternalError(() -> gateway(Duration.ofMillis(200)).assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()));
    }

    private HttpProjectIdentityGateway gateway(Duration timeout) { return new HttpProjectIdentityGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, timeout); }
    private void assertExternalError(Executable action) { BusinessException exception = assertThrows(BusinessException.class, action); assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", exception.getErrorCode().getCode()); }
    private void start(com.sun.net.httpserver.HttpHandler handler) throws IOException { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", handler); server.start(); }
    private static void capture(HttpExchange exchange, AtomicReference<String> method, AtomicReference<String> path, AtomicReference<String> body, AtomicReference<String> receivedToken, int status, String response) throws IOException { method.set(exchange.getRequestMethod()); path.set(exchange.getRequestURI().getPath()); body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); receivedToken.set(exchange.getRequestHeaders().getFirst("X-Internal-Token")); respond(exchange, status, response); }
    private static void respond(HttpExchange exchange, int status, String body) throws IOException { byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }
}
