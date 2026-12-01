package com.weave.common.ai.integration;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.exception.BusinessException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HttpDocumentReviewProjectGatewayTest {
    private final String token = UUID.randomUUID().toString();
    private HttpServer server;
    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test void noContentMapsToEmptyProject() throws Exception {
        start(204, "");
        assertTrue(gateway().findProjectId(UUID.randomUUID()).isEmpty());
    }

    @Test void serverErrorMapsToServiceUnavailable() throws Exception {
        start(500, "");
        BusinessException error = assertThrows(BusinessException.class,
                () -> gateway().findProjectId(UUID.randomUUID()));
        assertEquals("GLOBAL_SERVICE_UNAVAILABLE", error.getErrorCode().getCode());
    }

    private HttpDocumentReviewProjectGateway gateway() {
        return new HttpDocumentReviewProjectGateway("http://127.0.0.1:" + server.getAddress().getPort(), token,
                Duration.ofSeconds(5));
    }
    private void start(int status, String body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
    }
}
