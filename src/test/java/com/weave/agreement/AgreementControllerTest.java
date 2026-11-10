package com.weave.agreement;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.weave.agreement.controller.AgreementController;
import com.weave.agreement.service.AgreementService;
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

class AgreementControllerTest {

    private final AgreementService service = mock(AgreementService.class);
    private final UUID memberId = UUID.randomUUID();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        @SuppressWarnings("unchecked")
        ObjectProvider<CurrentMemberProvider> providers = mock(ObjectProvider.class);
        CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), memberId, CompanyRole.PM);
        when(providers.getIfAvailable()).thenReturn(request -> Optional.of(member));
        mvc = MockMvcBuilders.standaloneSetup(new AgreementController(service))
                .setCustomArgumentResolvers(new CurrentMemberArgumentResolver(providers))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void 인증_어댑터의_구성원_ID를_서비스에_전달한다() throws Exception {
        UUID reviewVersionId = UUID.randomUUID();
        when(service.listVersions(reviewVersionId, memberId)).thenReturn(List.of());

        mvc.perform(get("/api/v1/agreements/reviews/{reviewVersionId}/proposals", reviewVersionId))
                .andExpect(status().isOk());

        verify(service).listVersions(reviewVersionId, memberId);
    }

    @Test
    void 존재하지_않는_Enum은_400과_오류코드로_거부한다() throws Exception {
        mvc.perform(post("/api/v1/agreements/deliveries/{deliveryId}/responses", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "status": "APPROVEED",
                                  "responderName": "고객",
                                  "confirmedAt": "2026-11-03T00:00:00Z"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
    }
}
