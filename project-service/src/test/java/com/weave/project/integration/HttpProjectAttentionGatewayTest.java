package com.weave.project.integration;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import com.weave.global.auth.*;
import com.weave.global.exception.BusinessException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;

class HttpProjectAttentionGatewayTest {
    private HttpServer server;
    private final UUID project = UUID.randomUUID(), otherProject = UUID.randomUUID();
    private final CurrentMember actor = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
    private final AtomicInteger pages = new AtomicInteger();
    private String lastAuthorization, lastCompany, firstQuery;

    @AfterEach void stop() { if (server != null) server.stop(0); RequestContextHolder.resetRequestAttributes(); }

    @Test void paginatesExistingApiAndCountsRequestsWithTheApprovedReviewRule() throws Exception {
        start(false);
        var requests = gateway().read(List.of(project), actor);
        assertEquals(2, pages.get());
        assertTrue(firstQuery.contains("projectIds=" + project));
        assertEquals("Bearer user-token", lastAuthorization);
        assertEquals(actor.companyId().toString(), lastCompany);
        assertEquals(2, requests.size()); // Closed request and request without review work are excluded.
        assertTrue(requests.get(0).assignedToMe());
        assertTrue(requests.get(1).needsReanalysis());
        var summary = com.weave.project.dto.ProjectHomeAttention.from(requests);
        assertEquals(1, summary.needsReviewProjects());
        assertEquals(1, summary.assignedReviewRequests());
        assertEquals(1, summary.reanalysisRequests());
    }

    @Test void foreignProjectResponseIsNotAccepted() throws Exception {
        start(true);
        assertThrows(BusinessException.class, () -> gateway().read(List.of(project), actor));
    }

    @Test void noAccessibleProjectsNeedsNoRemoteRequest() {
        var gateway = new HttpProjectAttentionGateway("http://127.0.0.1:1", "token", Duration.ofMillis(100));
        assertTrue(gateway.read(List.of(), actor).isEmpty());
    }

    private void start(boolean wrongProject) throws Exception {
        var request = new MockHttpServletRequest(); request.addHeader("Authorization", "Bearer user-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/change-requests", exchange -> {
            int page = pages.getAndIncrement();
            if (page == 0) firstQuery = exchange.getRequestURI().getQuery();
            lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            lastCompany = exchange.getRequestHeaders().getFirst("X-Company-Id");
            String first = row(wrongProject ? otherProject : project, "RECEIVED", false, true);
            String second = row(project, "APPROVED", true, false);
            String closed = row(project, "CLOSED", true, true);
            String done = row(project, "APPROVED", false, true);
            String body = page == 0 ? "{\"items\":[" + first + "," + closed + "],\"hasNext\":true}"
                    : "{\"items\":[" + second + "," + done + "],\"hasNext\":false}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        }); server.start();
    }

    private String row(UUID projectId, String status, boolean reanalysis, boolean assigned) {
        return "{\"request\":{\"projectId\":\"" + projectId + "\",\"changeRequestId\":\"" + UUID.randomUUID()
                + "\",\"title\":\"요청\",\"progressStatus\":\"" + status + "\",\"needsReanalysis\":" + reanalysis
                + ",\"assigneeMemberId\":\"" + (assigned ? actor.companyMemberId() : UUID.randomUUID()) + "\"}}";
    }
    private HttpProjectAttentionGateway gateway() {
        return new HttpProjectAttentionGateway("http://127.0.0.1:" + server.getAddress().getPort(), "token", Duration.ofSeconds(2));
    }
}
