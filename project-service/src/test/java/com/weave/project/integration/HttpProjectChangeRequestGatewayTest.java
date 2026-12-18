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
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HttpProjectChangeRequestGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;
    @AfterEach void stopServer() { if (server != null) server.stop(0); }
    @Test @DisplayName("프로젝트별 변경 요청 수를 변환한다") void countsChangeRequests() throws IOException { UUID first = UUID.randomUUID(); UUID second = UUID.randomUUID(); start(e -> respond(e, 200, "{\"" + first + "\":{\"openCount\":2,\"totalCount\":5,\"openChangeCount\":1},\"" + second + "\":{\"openCount\":1,\"totalCount\":3}}")); Map<UUID, ProjectChangeRequestGateway.ChangeRequestCount> result = gateway().countChangeRequests(List.of(first, second)); assertEquals(2, result.get(first).openCount()); assertEquals(5, result.get(first).totalCount()); assertEquals(1, result.get(second).openCount()); assertEquals(1L, result.get(first).openChangeCount()); assertNull(result.get(second).openChangeCount()); }
    @Test @DisplayName("빈 projectIds는 HTTP 요청 없이 빈 Map을 반환한다") void returnsEmptyWithoutRequest() { AtomicInteger requests = new AtomicInteger(); ProjectChangeRequestGateway gateway = new HttpProjectChangeRequestGateway("http://127.0.0.1:1", token, Duration.ofMillis(200)); assertEquals(Map.of(), gateway.countChangeRequests(List.of())); assertEquals(0, requests.get()); }
    @Test @DisplayName("baselineId 쿼리로 재분석 대상 수를 조회한다") void countsReanalysisTargets() throws IOException { UUID baseline = UUID.randomUUID(); AtomicReference<String> query = new AtomicReference<>(); start(e -> { query.set(e.getRequestURI().getRawQuery()); respond(e, 200, "{\"count\":7}"); }); assertEquals(7, gateway().countReanalysisTargets(baseline)); assertEquals("baselineId=" + baseline, query.get()); }
    @Test @DisplayName("500 응답을 외부 미연결로 변환한다") void mapsServerError() throws IOException { start(e -> respond(e, 500, "")); BusinessException exception = assertThrows(BusinessException.class, () -> gateway().countReanalysisTargets(UUID.randomUUID())); assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", exception.getErrorCode().getCode()); }
    @Test @DisplayName("기준선 변경 알림을 POST하고 토큰과 여섯 본문 필드를 전달한다") void notifiesBaselineChanged() throws Exception { AtomicReference<String> method = new AtomicReference<>(); AtomicReference<String> path = new AtomicReference<>(); AtomicReference<String> body = new AtomicReference<>(); AtomicReference<String> header = new AtomicReference<>(); UUID project = UUID.randomUUID(); UUID previous = UUID.randomUUID(); UUID next = UUID.randomUUID(); UUID changedBy = UUID.randomUUID(); var changedAt = java.time.OffsetDateTime.parse("2026-11-26T10:00:00Z"); start(e -> { method.set(e.getRequestMethod()); path.set(e.getRequestURI().getPath()); header.set(e.getRequestHeaders().getFirst("X-Internal-Token")); body.set(new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); respond(e, 200, "{}"); }); var notice = new ProjectChangeRequestGateway.BaselineChangeNotice(project, previous, next, 2, changedBy, changedAt); gateway().notifyBaselineChanged(notice); var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body.get()); assertEquals("POST", method.get()); assertEquals("/internal/v1/change-requests/baseline-changed", path.get()); assertEquals(token, header.get()); assertEquals(project.toString(), json.get("projectId").asText()); assertEquals(previous.toString(), json.get("previousBaselineId").asText()); assertEquals(next.toString(), json.get("newBaselineId").asText()); assertEquals(2, json.get("newBaselineVersionNo").asInt()); assertEquals(changedBy.toString(), json.get("changedBy").asText()); assertEquals("2026-11-26T10:00:00Z", json.get("changedAt").asText()); }
    @Test @DisplayName("기준선 변경 알림 500을 외부 미연결로 변환한다") void mapsBaselineChangedServerError() throws IOException { start(e -> respond(e, 500, "")); BusinessException exception = assertThrows(BusinessException.class, () -> gateway().notifyBaselineChanged(new ProjectChangeRequestGateway.BaselineChangeNotice(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 2, UUID.randomUUID(), java.time.OffsetDateTime.now()))); assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", exception.getErrorCode().getCode()); }
    @Test @DisplayName("연결되지 않은 게이트웨이는 503 외부 미연결을 반환한다") void notConnectedGatewayReturnsServiceUnavailable() { BusinessException exception = assertThrows(BusinessException.class, () -> new NotConnectedProjectChangeRequestGateway().notifyBaselineChanged(new ProjectChangeRequestGateway.BaselineChangeNotice(UUID.randomUUID(), null, UUID.randomUUID(), 1, UUID.randomUUID(), java.time.OffsetDateTime.now()))); assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", exception.getErrorCode().getCode()); }
    private HttpProjectChangeRequestGateway gateway() { return new HttpProjectChangeRequestGateway("http://127.0.0.1:" + server.getAddress().getPort(), token, Duration.ofSeconds(5)); }
    private void start(com.sun.net.httpserver.HttpHandler handler) throws IOException { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", handler); server.start(); }
    private static void respond(HttpExchange exchange, int status, String body) throws IOException { exchange.getRequestBody().readAllBytes(); byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }
}
