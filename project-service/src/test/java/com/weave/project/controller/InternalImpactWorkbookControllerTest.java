package com.weave.project.controller;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.project.service.ImpactWorkbookService;
import com.weave.project.internal.ProjectInternalTokenInterceptor;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class InternalImpactWorkbookControllerTest {
    @Test void 내부토큰_인증과_자료없음_응답() throws Exception {
        var service=mock(ImpactWorkbookService.class); var projectId=UUID.randomUUID();
        when(service.current(projectId)).thenReturn(new ImpactWorkbookService.Current(null));
        var mvc=MockMvcBuilders.standaloneSetup(new InternalImpactWorkbookController(service))
            .setControllerAdvice(new GlobalExceptionHandler()).addInterceptors(new ProjectInternalTokenInterceptor("token"))
            .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules())).build();
        String path="/internal/v1/projects/"+projectId+"/impact-workbook";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("X-Internal-Token","wrong")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
        mvc.perform(get(path).header("X-Internal-Token","token")).andExpect(status().isOk()).andExpect(content().json("{\"workbook\":null}"));
    }
}
