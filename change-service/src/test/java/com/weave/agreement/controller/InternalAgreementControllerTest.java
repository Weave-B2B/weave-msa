package com.weave.agreement.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.weave.agreement.domain.ChargeType;
import com.weave.agreement.dto.AgreementDtos;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.global.exception.GlobalExceptionHandler;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalAgreementControllerTest {
    private final AgreementFacade facade = mock(AgreementFacade.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new InternalAgreementController(facade))
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    @DisplayName("합의 항목 API는 모든 필드와 문자열 chargeType을 반환한다")
    void returnsAgreementItemFieldsWithStringChargeType() throws Exception {
        UUID itemId = UUID.randomUUID();
        UUID agreementId = UUID.randomUUID();
        UUID requestItemId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(facade.getAgreementItem(itemId)).thenReturn(new com.weave.agreement.dto.AgreementItemView(
                itemId, agreementId, requestItemId, projectId, new BigDecimal("10.00"), "KRW",
                ChargeType.PAID, com.weave.agreement.domain.CommercialDecision.PAID, true, false, java.time.OffsetDateTime.now()));
        mvc.perform(get("/internal/v1/agreements/items/{id}", itemId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.agreementItemId").value(itemId.toString()))
                .andExpect(jsonPath("$.changeAgreementId").value(agreementId.toString()))
                .andExpect(jsonPath("$.projectId").value(projectId.toString()))
                .andExpect(jsonPath("$.agreedAmount").value(10.00))
                .andExpect(jsonPath("$.currency").value("KRW"))
                .andExpect(jsonPath("$.chargeType").value("PAID"));
    }

    @Test @DisplayName("없는 항목은 404를 반환한다")
    void returnsNotFoundForMissingItem() throws Exception {
        when(facade.getAgreementItem(org.mockito.ArgumentMatchers.any())).thenThrow(new BusinessException(GlobalErrorCode.NOT_FOUND));
        mvc.perform(get("/internal/v1/agreements/items/{id}", UUID.randomUUID())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("GLOBAL_NOT_FOUND"));
    }

    @Test @DisplayName("프로젝트 API는 프로젝트 ID를 반환한다")
    void returnsProjectId() throws Exception {
        UUID agreementId = UUID.randomUUID(), projectId = UUID.randomUUID();
        when(facade.getAgreement(agreementId)).thenReturn(new com.weave.agreement.dto.AgreementView(agreementId, projectId, null, null, com.weave.agreement.domain.CommercialDecision.PAID, null, "KRW", false, false, null, java.util.List.of()));
        mvc.perform(get("/internal/v1/agreements/{id}/project", agreementId)).andExpect(status().isOk()).andExpect(jsonPath("$.projectId").value(projectId.toString()));
    }

    @Test @DisplayName("없는 합의는 Facade의 404를 반환한다")
    void returnsNotFoundForMissingAgreement() throws Exception {
        when(facade.getAgreement(org.mockito.ArgumentMatchers.any())).thenThrow(new BusinessException(GlobalErrorCode.NOT_FOUND));
        mvc.perform(get("/internal/v1/agreements/{id}/project", UUID.randomUUID())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("GLOBAL_NOT_FOUND"));
    }
}
