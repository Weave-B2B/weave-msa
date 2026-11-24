package com.weave.estimate.controller;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.service.EstimateCalculationService;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.run.config.InternalServiceTokenInterceptor;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** AI Server가 호출하는 일정 계산 API(schedule-v1)의 snake_case 계약, 인증, 재현 검증. */
class InternalScheduleCalculationControllerTest {

    private static final String TOKEN = "test-token";
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private MockMvc mvc;
    private JsonNode sample;

    @BeforeEach
    void setUp() throws Exception {
        EstimateCalculationService service = new EstimateCalculationService(mock(EstimateProjectGateway.class),
                new CalcPolicyProperties("SYNTHETIC", true, new BigDecimal("0.10"), "HALF_UP", null, null, false),
                Clock.fixed(Instant.parse("2026-11-20T03:00:00Z"), ZoneOffset.UTC));
        mvc = MockMvcBuilders.standaloneSetup(new InternalEstimateCalculationController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .build();
        try (InputStream in = getClass().getResourceAsStream("/calc/schedule_v1_golden.json")) {
            sample = mapper.readTree(in).path("cases").get(0).path("request");
        }
    }

    @Test
    @DisplayName("토큰이 없으면 401")
    void missingToken() throws Exception {
        mvc.perform(post("/internal/v1/estimates/schedules").contentType(MediaType.APPLICATION_JSON)
                .content(sample.toString())).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("샘플 입력: 변경 후 완료일 12/1, 일정 영향 2영업일, 입력 스냅샷 포함")
    void calculatesSample() throws Exception {
        mvc.perform(post("/internal/v1/estimates/schedules").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(sample.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.formula_version").value("schedule-v1"))
                .andExpect(jsonPath("$.baseline.end").value("2026-11-26"))
                .andExpect(jsonPath("$.changed.end").value("2026-12-01"))
                .andExpect(jsonPath("$.estimated_end_date").value("2026-12-01"))
                .andExpect(jsonPath("$.impact_business_days").value(2))
                .andExpect(jsonPath("$.change_hours").value("20"))
                .andExpect(jsonPath("$.changed.allocations[3].task_id").value("T-REVIEW"))
                .andExpect(jsonPath("$.snapshot.inputs.start_date").value("2026-11-23"))
                .andExpect(jsonPath("$.snapshot.snapshot_id").isNotEmpty());
    }

    @Test
    @DisplayName("저장된 결과는 같은 입력으로 재현되고, 결과를 바꾸면 거부한다")
    void validatesStoredPlan() throws Exception {
        String body = mvc.perform(post("/internal/v1/estimates/schedules").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(sample.toString()))
                .andReturn().getResponse().getContentAsString();
        ObjectNode plan = (ObjectNode) mapper.readTree(body);
        mvc.perform(post("/internal/v1/estimates/schedules/validations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(plan.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
        plan.put("impact_business_days", 0);
        mvc.perform(post("/internal/v1/estimates/schedules/validations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(plan.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("변경 작업 시간 합계가 산정 시간과 다르면 400")
    void rejectsHourMismatch() throws Exception {
        ObjectNode request = sample.deepCopy();
        ((ObjectNode) request.path("change")).put("change_hours", 24);
        mvc.perform(post("/internal/v1/estimates/schedules").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(request.toString()))
                .andExpect(status().isBadRequest());
    }
}
