package com.weave.global.auth;
import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.Duration;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.UUID;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

class HttpMemberLookupTest {
    private final UUID user = UUID.randomUUID(), session = UUID.randomUUID(), company = UUID.randomUUID();

    @Test
    @DisplayName("쿼리·내부 토큰을 전송하고 세 상태를 매핑한다")
    void sendsQueryAndTokenAndMapsStatuses() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HttpMemberLookup lookup = new HttpMemberLookup(builder.build(), new IdentityProperties("http://identity/", Duration.ofSeconds(3)), "secret");
        server.expect(requestTo("http://identity/internal/v1/auth/members?userId=" + user + "&sessionId=" + session + "&companyId=" + company))
                .andExpect(header("X-Internal-Token", "secret"))
                .andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"status\":\"ACTIVE_MEMBER\",\"companyMemberId\":\"" + company + "\",\"companyRole\":\"PM\"}"));
        assertEquals(MemberLookup.LookupStatus.ACTIVE_MEMBER, lookup.find(user, session, company).status());
        server.verify();
    }

    @Test
    @DisplayName("비활성 세션과 비구성원 응답을 그대로 반환한다")
    void mapsInactiveAndNotMember() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HttpMemberLookup lookup = new HttpMemberLookup(builder.build(), new IdentityProperties("http://identity", Duration.ofSeconds(3)), "secret");
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/members?"))).andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"INACTIVE_SESSION\",\"companyMemberId\":null,\"companyRole\":null}"));
        assertEquals(MemberLookup.LookupStatus.INACTIVE_SESSION, lookup.find(user, session, company).status());
        server.verify();
        RestClient.Builder secondBuilder = RestClient.builder();
        MockRestServiceServer secondServer = MockRestServiceServer.bindTo(secondBuilder).build();
        HttpMemberLookup secondLookup = new HttpMemberLookup(secondBuilder.build(), new IdentityProperties("http://identity", Duration.ofSeconds(3)), "secret");
        secondServer.expect(requestTo(org.hamcrest.Matchers.containsString("/members?"))).andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"NOT_MEMBER\",\"companyMemberId\":null,\"companyRole\":null}"));
        assertEquals(MemberLookup.LookupStatus.NOT_MEMBER, secondLookup.find(user, session, company).status());
    }

    @Test
    @DisplayName("401·500·형식 오류를 503으로 변환한다")
    void convertsFailuresToServiceUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HttpMemberLookup lookup = new HttpMemberLookup(builder.build(), new IdentityProperties("http://identity", Duration.ofSeconds(3)), "secret");
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/members?"))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/members?"))).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/members?"))).andRespond(withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"UNKNOWN\"}"));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> lookup.find(user, session, company)).isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertEquals(GlobalErrorCode.SERVICE_UNAVAILABLE, ((BusinessException) e).getErrorCode()));
        }
        assertThatThrownBy(() -> lookup.find(user, session, company)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("연결할 수 없는 포트는 503으로 변환한다")
    void convertsConnectionFailureToServiceUnavailable() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        HttpMemberLookup lookup = new HttpMemberLookup(RestClient.builder().build(),
                new IdentityProperties("http://127.0.0.1:" + port, Duration.ofMillis(200)), "secret");
        assertThatThrownBy(() -> lookup.find(user, session, company)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertEquals(GlobalErrorCode.SERVICE_UNAVAILABLE, ((BusinessException) e).getErrorCode()));
    }

    @Test
    @DisplayName("identity 응답이 timeout보다 늦으면 503으로 변환한다")
    void convertsTimeoutToServiceUnavailable() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/internal/v1/auth/members", exchange -> {
            try { Thread.sleep(500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });
        server.start();
        try {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(Duration.ofMillis(200));
            factory.setReadTimeout(Duration.ofMillis(200));
            HttpMemberLookup lookup = new HttpMemberLookup(RestClient.builder().requestFactory(factory).build(),
                    new IdentityProperties("http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(200)), "secret");
            assertThatThrownBy(() -> lookup.find(user, session, company)).isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertEquals(GlobalErrorCode.SERVICE_UNAVAILABLE, ((BusinessException) e).getErrorCode()));
        } finally {
            server.stop(0);
        }
    }
}
