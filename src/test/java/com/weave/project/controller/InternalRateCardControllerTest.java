package com.weave.project.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import com.weave.run.config.InternalServiceTokenInterceptor;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalRateCardControllerTest {

    private static final String TOKEN = "test-token";

    private final UUID projectId = UUID.randomUUID();
    private final UUID rateCardId = UUID.randomUUID();
    private final UUID roleRateId = UUID.randomUUID();
    private final UUID jobRoleId = UUID.randomUUID();

    private ProjectFacade projectFacade;
    private RateCardVersionRepository rateCardVersionRepository;
    private RoleRateRepository roleRateRepository;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        projectFacade = mock(ProjectFacade.class);
        rateCardVersionRepository = mock(RateCardVersionRepository.class);
        roleRateRepository = mock(RoleRateRepository.class);

        InternalRateCardController controller = new InternalRateCardController(
                projectFacade, rateCardVersionRepository, roleRateRepository);

        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    @Test
    @DisplayName("서비스 토큰이 없으면 401")
    void missingToken_401() throws Exception {
        mvc.perform(get("/internal/v1/projects/" + projectId + "/rate-card"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("프로젝트의 현재 단가표를 정상 조회한다")
    void currentRateCard_ok() throws Exception {
        RateCardResponse rateCard = new RateCardResponse(
                rateCardId, 1, LocalDate.of(2026, 1, 1), BigDecimal.valueOf(8), "KRW",
                List.of(new RoleRateResponse(roleRateId, jobRoleId, JobRoleCode.BE, "BE",
                        BigDecimal.valueOf(500000), BigDecimal.valueOf(700000))),
                OffsetDateTime.now(), UUID.randomUUID()
        );
        when(projectFacade.findCurrentRateCard(projectId)).thenReturn(Optional.of(rateCard));

        mvc.perform(get("/internal/v1/projects/" + projectId + "/rate-card")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rateCardVersionId").value(rateCardId.toString()))
                .andExpect(jsonPath("$.rateCurrency").value("KRW"))
                .andExpect(jsonPath("$.roleRates[0].jobRoleCode").value("BE"))
                .andExpect(jsonPath("$.roleRates[0].sellingRate").value(700000));
    }

    @Test
    @DisplayName("단가표가 존재하지 않으면 400을 반환한다")
    void currentRateCard_notFound() throws Exception {
        when(projectFacade.findCurrentRateCard(projectId)).thenReturn(Optional.empty());

        mvc.perform(get("/internal/v1/projects/" + projectId + "/rate-card")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_RATE_CARD_NOT_FOUND"));
    }

    @Test
    @DisplayName("단가표 ID로 직접 조회 시 존재하지 않으면 400을 반환한다")
    void rateCardById_notFound() throws Exception {
        when(rateCardVersionRepository.findById(rateCardId)).thenReturn(Optional.empty());

        mvc.perform(get("/internal/v1/rate-cards/" + rateCardId)
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_RATE_CARD_NOT_FOUND"));
    }
}
