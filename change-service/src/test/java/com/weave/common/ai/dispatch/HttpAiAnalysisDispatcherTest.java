package com.weave.common.ai.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class HttpAiAnalysisDispatcherTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private final AtomicReference<String> token = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private volatile int status = 202;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/analyses", exchange -> {
            token.set(exchange.getRequestHeaders().getFirst("X-Internal-Token"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HttpAiAnalysisDispatcher dispatcher(String baseUrl) {
        return new HttpAiAnalysisDispatcher(new AiServerProperties(baseUrl, Duration.ofSeconds(2)), "tok",
                RestClient.builder());
    }

    @Test
    @DisplayName("분석 ID·유형·입력을 서비스 토큰과 함께 보낸다")
    void postsRequest() throws Exception {
        UUID id = UUID.randomUUID();
        JsonNode input = mapper.readTree("{\"context\":{\"baseline_id\":\"b\"},\"items\":[]}");
        dispatcher("http://127.0.0.1:" + server.getAddress().getPort()).dispatch(id, "SCOPE", input);

        assertThat(token.get()).isEqualTo("tok");
        JsonNode sent = mapper.readTree(body.get());
        assertThat(sent.path("aiAnalysisId").asText()).isEqualTo(id.toString());
        assertThat(sent.path("analysisType").asText()).isEqualTo("SCOPE");
        assertThat(sent.path("input")).isEqualTo(input);
    }

    @Test
    @DisplayName("AI 서버가 오류를 돌려주면 예외")
    void errorStatusThrows() {
        status = 503;
        HttpAiAnalysisDispatcher d = dispatcher("http://127.0.0.1:" + server.getAddress().getPort());
        assertThatThrownBy(() -> d.dispatch(UUID.randomUUID(), "SCOPE", mapper.createObjectNode()))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("주소가 비어 있으면 어떤 유형도 보내지 않고, 주소가 있으면 SCOPE만 보낸다")
    void supports() {
        assertThat(dispatcher("").supports("SCOPE")).isFalse();
        HttpAiAnalysisDispatcher d = dispatcher("http://ai");
        assertThat(d.supports("SCOPE")).isTrue();
        assertThat(d.supports("DECOMPOSITION")).isTrue();
        assertThat(d.supports("PROPOSAL_DRAFT")).isFalse();
    }
}
