package com.weave.project.integration;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.*;

class HttpProjectMarginGatewayTest {
    private HttpServer server;
    @AfterEach void stop() { if (server != null) server.stop(0); }
    @Test @DisplayName("최종 합의 응답을 창구 record로 매핑한다") void mapsResponse() throws Exception {
        start(200, "[{\"agreementId\":\"00000000-0000-0000-0000-000000000001\",\"amount\":100,\"currency\":\"KRW\",\"finalizedAt\":\"2026-11-30T00:00:00Z\"}]");
        var result = gateway().listFinalizedAmounts(UUID.randomUUID());
        assertEquals("KRW", result.getFirst().currency()); assertEquals(100, result.getFirst().amount().intValue());
    }
    @Test @DisplayName("change 업무 오류를 그대로 전달한다") void passesBusinessError() throws Exception {
        start(409, "{\"code\":\"CHANGE_CONFLICT\",\"message\":\"충돌\",\"retryable\":false}");
        var error = assertThrows(BusinessException.class, () -> gateway().listFinalizedAmounts(UUID.randomUUID()));
        assertEquals("CHANGE_CONFLICT", error.getErrorCode().getCode());
    }
    @Test @DisplayName("연결 실패를 project 외부 미연결 오류로 변환한다") void mapsConnectionFailure() {
        var error = assertThrows(BusinessException.class, () -> new HttpProjectMarginGateway("http://127.0.0.1:1", "t", Duration.ofMillis(100)).listFinalizedAmounts(UUID.randomUUID()));
        assertEquals("PROJECT_EXTERNAL_NOT_CONNECTED", error.getErrorCode().getCode());
    }
    private HttpProjectMarginGateway gateway() { return new HttpProjectMarginGateway("http://127.0.0.1:" + server.getAddress().getPort(), "token", Duration.ofSeconds(2)); }
    private void start(int status, String body) throws Exception { server=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),0); server.createContext("/", e -> respond(e,status,body)); server.start(); }
    private static void respond(HttpExchange e,int status,String body) throws java.io.IOException { e.getRequestBody().readAllBytes(); byte[] b=body.getBytes(StandardCharsets.UTF_8); e.sendResponseHeaders(status,b.length); try(var o=e.getResponseBody()){o.write(b);} }
}
