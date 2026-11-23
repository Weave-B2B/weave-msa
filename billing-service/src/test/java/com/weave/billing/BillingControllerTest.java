package com.weave.billing;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.weave.billing.controller.BillingController;
import com.weave.billing.dto.BillingDtos.EligibilityView;
import com.weave.billing.service.BillingService;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberArgumentResolver;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.global.exception.GlobalExceptionHandler;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class BillingControllerTest {
    private final BillingService service = mock(BillingService.class);
    private final UUID memberId = UUID.randomUUID();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        @SuppressWarnings("unchecked")
        ObjectProvider<CurrentMemberProvider> providers = mock(ObjectProvider.class);
        var member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), memberId, CompanyRole.PM);
        when(providers.getIfAvailable()).thenReturn(request -> Optional.of(member));
        mvc = MockMvcBuilders.standaloneSetup(new BillingController(service))
                .setCustomArgumentResolvers(new CurrentMemberArgumentResolver(providers))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void 공통_인증의_구성원_ID를_F_서비스에_전달한다() throws Exception {
        UUID itemId = UUID.randomUUID();
        when(service.executionEligibility(itemId, memberId))
                .thenReturn(new EligibilityView(itemId, true, List.of()));

        mvc.perform(get("/api/v1/billing/agreement-items/{id}/execution-eligibility", itemId))
                .andExpect(status().isOk());

        verify(service).executionEligibility(itemId, memberId);
    }

    @Test
    void 존재하지_않는_실행상태는_400으로_거부한다() throws Exception {
        mvc.perform(patch("/api/v1/billing/executions/{id}/status", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"COMPLETEED","reason":"오타 상태"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
    }
}
