package com.weave.project.integration;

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
    @Test @DisplayName("프로젝트별 변경 요청 수를 변환한다") void countsChangeRequests() throws IOException { UUID first = UUID.randomUUID(); UUID second = UUID.randomUUID(); start(e -> respond(e, 200, "{\"" + first + "\":{\"openCount\":2,\"totalCount\":5},\"" + second + "\":{\"openCount\":1,\"totalCount\":3}}")); Map<UUID, ProjectChangeRequestGateway.ChangeRequestCount> result = gateway().countChangeRequests(List.of(first, second)); assertEquals(2, result.get(first).openCount()); assertEquals(5, result.get(first).totalCount()); assertEquals(1, result.get(second).openCount()); }
    @Test @DisplayName("빈 projectIds는 HTTP 요청 없이 빈 Map을 반환한다") void returnsEmptyWithoutRequest() { AtomicInteger requests = new AtomicInteger(); ProjectChangeRequestGateway gateway = new HttpProjectChangeRequestGateway("http://localhost:1", token, Duration.ofMillis(200)); assertEquals(Map.of(), gateway.countChangeRequests(List.of())); assertEquals(0, requests.get()); }
    @Test @DisplayName("baselineId 쿼리로 재분석 대상 수를 조회한다") void countsReanalysisTargets() throws IOException { UUID baseline = UUID.randomUUID(); AtomicReference<String> query = new AtomicReference<>(); start(e -> { query.set(e.getRequestURI().getRawQuery()); respond(e, 200, "{\"count\":7}"); }); assertEquals(7, gateway().countReanalysisTargets(baseline)); assertEquals("baselineId=" + baseline, query.get()); }
    @Test @DisplayName("500 응답을 외부 미연결로 변환한다") void mapsServerError() throws IOException { start(e -> respond(e, 500, "")); BusinessException exception = assertThrows(BusinessException.class, () -> gateway().countReanalysisTargets(UUID.randomUUID())); assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", exception.getErrorCode().getCode()); }
    private HttpProjectChangeRequestGateway gateway() { return new HttpProjectChangeRequestGateway("http://localhost:" + server.getAddress().getPort(), token, Duration.ofSeconds(1)); }
    private void start(com.sun.net.httpserver.HttpHandler handler) throws IOException { server = HttpServer.create(new InetSocketAddress(0), 0); server.createContext("/", handler); server.start(); }
    private static void respond(HttpExchange exchange, int status, String body) throws IOException { exchange.getRequestBody().readAllBytes(); byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(status, bytes.length); try (var output = exchange.getResponseBody()) { output.write(bytes); } }
}
