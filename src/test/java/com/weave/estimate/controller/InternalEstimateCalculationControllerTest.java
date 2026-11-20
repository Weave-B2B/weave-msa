package com.weave.estimate.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.service.EstimateCalculationService;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.facade.ProjectFacade;
import com.weave.run.config.InternalServiceTokenInterceptor;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** AI Server가 호출하는 계산 API의 snake_case 계약과 토큰 인증을 확인한다. */
class InternalEstimateCalculationControllerTest {

    private static final String TOKEN = "test-token";
    private final UUID projectId = UUID.randomUUID();
    private final UUID rateCardId = UUID.randomUUID();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ProjectFacade projectFacade = mock(ProjectFacade.class);
        when(projectFacade.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(new RateCardResponse(
                rateCardId, 1, null, new BigDecimal("8"), "KRW", List.of(new RoleRateResponse(UUID.randomUUID(),
                UUID.randomUUID(), JobRoleCode.BE, "BE", new BigDecimal("500000"), new BigDecimal("700000"))),
                OffsetDateTime.now(), UUID.randomUUID())));
        EstimateCalculationService service = new EstimateCalculationService(projectFacade,
                new CalcPolicyProperties("SYNTHETIC", true, new BigDecimal("0.10"), "HALF_UP", null, null, false),
                Clock.fixed(Instant.parse("2026-11-17T03:00:00Z"), ZoneOffset.UTC));
        mvc = MockMvcBuilders.standaloneSetup(new InternalEstimateCalculationController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    private String body(String md) {
        return "{\"rate_card_id\":\"" + rateCardId + "\",\"project_id\":\"" + projectId
                + "\",\"lines\":[{\"key\":\"E1L1\",\"role\":\"BE\",\"md\":" + md + "}]}";
    }

    @Test
    @DisplayName("토큰이 없으면 401")
    void missingToken() throws Exception {
        mvc.perform(post("/internal/v1/estimates/calculations").contentType(MediaType.APPLICATION_JSON).content(body("2.0")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("AI 참조 구현과 같은 snake_case 응답: 공급가액·부가세·소요 영업일")
    void calculates() throws Exception {
        mvc.perform(post("/internal/v1/estimates/calculations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body("2.0")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.pricing.formula_version").value("calc-v1"))
                .andExpect(jsonPath("$.pricing.hours_per_md").value("8"))
                .andExpect(jsonPath("$.pricing.lines[0].key").value("E1L1"))
                .andExpect(jsonPath("$.pricing.labor_price").value(1400000))
                .andExpect(jsonPath("$.pricing.supply_amount").value(1400000))
                .andExpect(jsonPath("$.pricing.vat_amount").value(140000))
                .andExpect(jsonPath("$.pricing.total_with_vat").value(1540000))
                .andExpect(jsonPath("$.pricing.policy_status").value("SYNTHETIC"))
                .andExpect(jsonPath("$.pricing.provisional").value(true))
                .andExpect(jsonPath("$.schedule.work_business_days_by_role.BE").value(2))
                .andExpect(jsonPath("$.schedule.estimated_end_date").doesNotExist());
    }

    @Test
    @DisplayName("0.5 단위가 아닌 공수는 400")
    void invalidMd() throws Exception {
        mvc.perform(post("/internal/v1/estimates/calculations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body("0.25")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("항목 인건비는 공식 계산 결과와 같은 Totals 계약으로 반환")
    void laborTotals() throws Exception {
        mvc.perform(post("/internal/v1/estimates/labor-totals").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(body("2.0")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.md").value(2))
                .andExpect(jsonPath("$.md_by_role.BE").value(2))
                .andExpect(jsonPath("$.price").value(1400000))
                .andExpect(jsonPath("$.cost").value(1000000))
                .andExpect(jsonPath("$.margin").value(0.2857))
                .andExpect(jsonPath("$.vat_included").value(false));
    }

    private com.fasterxml.jackson.databind.node.ObjectNode validationBody() throws Exception {
        String response = mvc.perform(post("/internal/v1/estimates/calculations")
                .header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content(body("2.0")))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        var mapper = new ObjectMapper();
        var result = mapper.readTree(response);
        var pricing = (com.fasterxml.jackson.databind.node.ObjectNode) result.path("pricing");
        result.path("snapshot").properties().forEach(e -> pricing.set(e.getKey(), e.getValue()));
        var payload = mapper.createObjectNode();
        payload.set("pricing", pricing);
        payload.put("project_id", projectId.toString());
        payload.put("rate_card_id", rateCardId.toString());
        return payload;
    }

    @Test
    @DisplayName("AI가 제출한 스냅샷을 재계산 검증하고 금액 변조는 거절")
    void validatesSnapshot() throws Exception {
        var payload = validationBody();
        mvc.perform(post("/internal/v1/estimates/validations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(payload.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.snapshot_id").value(payload.path("pricing").path("snapshot_id").asText()));
        ((com.fasterxml.jackson.databind.node.ObjectNode) payload.path("pricing")).put("total_with_vat", 1);
        mvc.perform(post("/internal/v1/estimates/validations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(payload.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("신규 계산 경로도 토큰 없이 접근할 수 없음")
    void newPathsRequireToken() throws Exception {
        for (String path : java.util.List.of("labor-totals", "validations")) {
            mvc.perform(post("/internal/v1/estimates/" + path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("공식 승인 검증은 미확정 정책·경비를 거절하고 단가표 변경도 거절")
    void validationGates() throws Exception {
        var payload = validationBody();
        payload.put("require_confirmed", true);
        mvc.perform(post("/internal/v1/estimates/validations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(payload.toString()))
                .andExpect(status().isBadRequest());
        payload.put("require_confirmed", false).put("rate_card_id", UUID.randomUUID().toString());
        mvc.perform(post("/internal/v1/estimates/validations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(payload.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("외부 요청이 단가를 임의로 지정해 공식 계산을 우회할 수 없음")
    void rejectsRateOverrides() throws Exception {
        String input = body("2.0").replace("\"md\":", "\"sell_rate\":1,\"md\":");
        mvc.perform(post("/internal/v1/estimates/calculations").header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(input))
                .andExpect(status().isBadRequest());
    }
}
