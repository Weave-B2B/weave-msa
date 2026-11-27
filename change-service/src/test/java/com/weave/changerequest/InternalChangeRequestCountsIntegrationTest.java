package com.weave.changerequest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changeservice.ChangeServiceApplication;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

// 이 테스트만 쓰는 컨텍스트라 연결 풀을 줄이고 끝나면 닫는다 (다른 루트 DB 테스트 컨텍스트와 합쳐 Postgres 연결 한도를 넘지 않게)
@SpringBootTest(classes = ChangeServiceApplication.class, properties = {
        "app.internal.service-token=test-token",
        "spring.datasource.hikari.maximum-pool-size=2"})
@DirtiesContext
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class InternalChangeRequestCountsIntegrationTest {
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ChangeRequestRepository changeRequestRepository;

    @Test
    void countsOpenAndClosedChangeRequestsFromDatabase() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        changeRequestRepository.save(ChangeRequest.create(projectId, null, "CR-1", "open", "NORMAL",
                "OPEN", OffsetDateTime.now(), actorId));
        changeRequestRepository.save(ChangeRequest.create(projectId, null, "CR-2", "closed", "NORMAL",
                "CLOSED", OffsetDateTime.now(), actorId));
        changeRequestRepository.save(ChangeRequest.create(projectId, null, "CR-3", "cancelled", "NORMAL",
                "CANCELLED", OffsetDateTime.now(), actorId));

        mockMvc.perform(post("/internal/v1/change-requests/counts")
                        .header("X-Internal-Token", "test-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectIds\":[\"" + projectId + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['" + projectId + "'].openCount").value(1))
                .andExpect(jsonPath("$['" + projectId + "'].totalCount").value(3));
    }
}
