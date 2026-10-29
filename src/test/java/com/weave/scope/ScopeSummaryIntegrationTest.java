package com.weave.scope;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C-11 통합 테스트: 앱 전체로 HTTP 요청부터 응답까지 확인한다.
 * B 연동 전이라 집계 대상 항목이 없어 0건 응답만 확인한다 (집계 로직은 ScopeSummaryPersistenceTest).
 * WEAVE_DB_TEST=true 일 때만 실행.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ScopeSummaryIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("B 연동 전에는 범위 요약이 0건, 검토 버전·AI 집계 null로 나온다")
    void summaryBeforeChangeRequestLookup() throws Exception {
        UUID changeRequestId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/scope-summary",
                        UUID.randomUUID(), changeRequestId)
                        .requestAttr("authenticatedCompanyMemberId", UUID.randomUUID()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changeRequestId").value(changeRequestId.toString()))
                .andExpect(jsonPath("$.reviewVersionId").doesNotExist())
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.pm.judgedItems").value(0))
                .andExpect(jsonPath("$.pm.unjudged").value(0))
                .andExpect(jsonPath("$.ai").doesNotExist());
    }
}
