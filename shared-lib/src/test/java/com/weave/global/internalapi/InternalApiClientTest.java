package com.weave.global.internalapi;
import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;

class InternalApiClientTest {
    private HttpServer server;
    private final String token = UUID.randomUUID().toString();

    @AfterEach
    void stopServer() { if (server != null) server.stop(0); }

    @Test
    @DisplayName("GET 정상 응답을 읽는다")
    void getsResponse() throws Exception {
        start(exchange -> respond(exchange, 200, "{\"value\":\"ok\"}"));
        assertEquals("ok", client().get("/items", Item.class).value());
    }

    @Test
    @DisplayName("POST 본문과 Content-Type을 보낸다")
    void postsJsonBody() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        start(exchange -> { body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); contentType.set(exchange.getRequestHeaders().getFirst("Content-Type")); respond(exchange, 200, "{\"value\":\"ok\"}"); });
        client().post("/items", new Request("hello"), Item.class);
        assertEquals("{\"name\":\"hello\"}", body.get());
        assertTrue(contentType.get().startsWith("application/json"));
    }

    @Test
    @DisplayName("ParameterizedTypeReference로 중첩 응답을 읽는다")
    void getsParameterizedResponse() throws Exception {
        UUID id = UUID.randomUUID();
        start(exchange -> respond(exchange, 200, "{\"" + id + "\":[{\"value\":\"ok\"}]}"));
        ParameterizedTypeReference<Map<UUID, List<Item>>> type = new ParameterizedTypeReference<>() {};
        assertEquals("ok", client().get("/items", type).get(id).get(0).value());
    }

    @Test
    @DisplayName("날짜 필드를 읽고 요청 날짜를 ISO 문자열로 보낸다")
    void handlesJavaTime() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        start(exchange -> { body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); respond(exchange, 200, "{\"at\":\"2026-01-02T03:04:05+09:00\",\"date\":\"2026-01-02\"}"); });
        DateBody result = client().post("/dates", new DateBody(OffsetDateTime.parse("2026-01-02T03:04:05+09:00"), LocalDate.of(2026, 1, 2)), DateBody.class);
        assertEquals(LocalDate.of(2026, 1, 2), result.date());
        assertTrue(body.get().contains("2026-01-02") || body.get().contains("2026-01-01T18:04:05"));
        assertTrue(body.get().contains("T") || body.get().contains("2026-01-02"));
        assertTrue(body.get().contains("2026-01-02"));
    }

    @Test
    @DisplayName("모르는 응답 필드가 있어도 읽는다")
    void ignoresUnknownFields() throws Exception { start(exchange -> respond(exchange, 200, "{\"value\":\"ok\",\"newField\":true}")); assertEquals("ok", client().get("/items", Item.class).value()); }

    @Test
    @DisplayName("경로 변수와 쿼리 파라미터를 전달하고 토큰을 보낸다")
    void encodesPathAndSendsQueryAndToken() throws Exception {
        AtomicReference<String> path = new AtomicReference<>(), query = new AtomicReference<>(), receivedToken = new AtomicReference<>();
        start(exchange -> { path.set(exchange.getRequestURI().getPath()); query.set(exchange.getRequestURI().getQuery()); receivedToken.set(exchange.getRequestHeaders().getFirst("X-Internal-Token")); respond(exchange, 200, "{\"value\":\"ok\"}"); });
        client().get("/items/{id}?q={q}", Item.class, "한글 값", "a b");
        assertEquals("/items/한글 값", path.get()); assertEquals("q=a b", query.get()); assertEquals(token, receivedToken.get());
    }

    @Test
    @DisplayName("추가 헤더를 내부 요청에 붙인다")
    void sendsAdditionalHeader() throws Exception {
        AtomicReference<String> actor = new AtomicReference<>();
        start(exchange -> { actor.set(exchange.getRequestHeaders().getFirst("X-Actor-Member-Id")); respond(exchange, 200, "{\"value\":\"ok\"}"); });
        client().getWithHeader("/items", Item.class, "X-Actor-Member-Id", "member-1");
        assertEquals("member-1", actor.get());
    }

    @Test
    @DisplayName("204 선택 응답은 빈 Optional이다")
    void mapsOptionalNoContent() throws Exception { start(exchange -> respond(exchange, 204, "")); assertEquals(Optional.empty(), client().getOptional("/items", Item.class)); }

    @Test
    @DisplayName("200 선택 응답은 값을 반환한다")
    void mapsOptionalValue() throws Exception { start(exchange -> respond(exchange, 200, "{\"value\":\"ok\"}")); assertEquals("ok", client().getOptional("/items", Item.class).orElseThrow().value()); }

    @Test
    @DisplayName("POST 204는 정상 처리한다")
    void postsNoContent() throws Exception { start(exchange -> respond(exchange, 204, "")); client().postNoContent("/items", new Request("hello")); }

    @Test
    @DisplayName("400 403 404 409 업무 오류를 그대로 전달한다")
    void mapsRemoteBusinessErrors() throws Exception {
        for (int status : List.of(400, 403, 404, 409)) {
            start(exchange -> respond(exchange, status, "{\"code\":\"COMMON_X\",\"message\":\"m\",\"retryable\":false}"));
            RemoteBusinessException exception = assertThrows(RemoteBusinessException.class, () -> client().get("/error", Item.class));
            assertEquals(status, exception.getStatus().value()); assertEquals("COMMON_X", exception.getErrorCode().getCode()); assertEquals("m", exception.getMessage()); assertFalse(exception.getErrorCode().isRetryable());
            server.stop(0); server = null;
        }
    }

    @Test
    @DisplayName("401 500 503은 외부 미연결이다")
    void mapsUnavailableStatuses() throws Exception {
        for (int status : List.of(401, 500, 503)) { start(exchange -> respond(exchange, status, "")); assertNotConnected(() -> client().get("/error", Item.class)); server.stop(0); server = null; }
    }

    @Test
    @DisplayName("형식이 아닌 4xx 본문은 외부 미연결이다")
    void mapsInvalidErrorBodies() throws Exception {
        for (String body : List.of("<html>bad</html>", "", "{\"message\":\"m\"}")) { start(exchange -> respond(exchange, 400, body)); BusinessException exception = assertThrows(BusinessException.class, () -> client().get("/error", Item.class)); assertNotNull(exception.getCause()); server.stop(0); server = null; }
    }

    @Test
    @DisplayName("잘못된 성공 응답 본문은 원인 예외를 보존한다")
    void preservesResponseDecodeCause() throws Exception {
        start(exchange -> respond(exchange, 200, "{bad-json"));
        BusinessException exception = assertThrows(BusinessException.class, () -> client().get("/bad", Item.class));
        assertEquals(GlobalErrorCode.SERVICE_UNAVAILABLE, exception.getErrorCode());
        assertNotNull(exception.getCause());
    }

    @Test
    @DisplayName("시간 초과와 연결 거부는 외부 미연결이고 토큰을 노출하지 않는다")
    void mapsNetworkFailures() throws Exception {
        start(exchange -> { try { Thread.sleep(500); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); } });
        BusinessException timeout = assertThrows(BusinessException.class, () -> new InternalApiClient(baseUrl(), token, Duration.ofMillis(200), GlobalErrorCode.SERVICE_UNAVAILABLE).get("/slow", Item.class));
        assertNotNull(timeout.getCause());
        assertFalse(timeout.getMessage().contains(token));
        BusinessException refused = assertThrows(BusinessException.class, () -> new InternalApiClient("http://127.0.0.1:1", token, Duration.ofMillis(200), GlobalErrorCode.SERVICE_UNAVAILABLE).get("/items", Item.class));
        assertNotNull(refused.getCause());
    }

    @Test
    @DisplayName("실패 로그에 내부 토큰을 남기지 않는다")
    void doesNotLogInternalToken() {
        var logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(InternalApiClient.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            BusinessException exception = assertThrows(BusinessException.class,
                    () -> new InternalApiClient("http://127.0.0.1:1", token, Duration.ofMillis(200), GlobalErrorCode.SERVICE_UNAVAILABLE)
                            .get("/token-check?memberId={memberId}", Item.class, "00000000-0000-0000-0000-000000000099"));
            assertNotNull(exception.getCause());
            assertTrue(appender.list.stream().allMatch(event -> !event.getFormattedMessage().contains(token)));
            String logs = appender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", String::concat);
            assertFalse(logs.contains("00000000-0000-0000-0000-000000000099"));
            assertTrue(logs.contains("ConnectException"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("시간 초과 로그에는 가장 안쪽 원인만 남긴다")
    void logsSpecificTimeoutCause() throws Exception {
        var logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(InternalApiClient.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            start(exchange -> {
                try { Thread.sleep(500); } catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
            });
            assertThrows(BusinessException.class, () -> new InternalApiClient(baseUrl(), token, Duration.ofMillis(100), GlobalErrorCode.SERVICE_UNAVAILABLE)
                    .get("/slow?memberId={memberId}", Item.class, "00000000-0000-0000-0000-000000000098"));
            String logs = appender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", String::concat);
            assertFalse(logs.contains("00000000-0000-0000-0000-000000000098"));
            assertTrue(logs.contains("SocketTimeoutException"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("필수 응답의 200 빈 본문과 GET 204는 외부 미연결이다")
    void mapsMissingRequiredResponse() throws Exception {
        start(exchange -> respond(exchange, 200, "")); assertNotConnected(() -> client().get("/items", Item.class)); server.stop(0);
        start(exchange -> respond(exchange, 204, "")); assertNotConnected(() -> client().get("/items", Item.class));
    }

    private void assertNotConnected(Runnable executable) { BusinessException exception = assertThrows(BusinessException.class, executable::run); assertEquals(GlobalErrorCode.SERVICE_UNAVAILABLE, exception.getErrorCode()); assertFalse(exception.getMessage().contains(token)); }
    private InternalApiClient client() { return new InternalApiClient(baseUrl(), token, Duration.ofSeconds(1), GlobalErrorCode.SERVICE_UNAVAILABLE); }
    private String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    private void start(com.sun.net.httpserver.HttpHandler handler) throws IOException { server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0); server.createContext("/", handler); server.start(); }
    private static void respond(HttpExchange exchange, int status, String body) throws IOException { byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.getResponseHeaders().set("Content-Type", "application/json"); exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length); if (bytes.length > 0) exchange.getResponseBody().write(bytes); exchange.close(); }
    private record Item(String value) {}
    private record Request(String name) {}
    private record DateBody(OffsetDateTime at, LocalDate date) {}
}
