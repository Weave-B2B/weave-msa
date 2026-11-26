package com.weave.global.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.weave.global.internalapi.RemoteBusinessException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 입력 오류가 500이 아니라 정해진 상태 코드·오류 코드로 나가는지 확인한다.
 * Spring 컨텍스트·DB 없이 테스트 전용 컨트롤러로 실행한다.
 */
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // ---------- 400 GLOBAL_INVALID_INPUT ----------

    @Test
    void enum에_없는_값은_400() throws Exception {
        postJson("{\"status\":\"WRONG\",\"id\":\"" + UUID.randomUUID() + "\",\"name\":\"a\"}")
                .andExpect(invalidInput())
                .andExpect(jsonPath("$.message", containsString("status")));
    }

    @Test
    void 깨진_JSON은_400() throws Exception {
        postJson("{\"status\":")
                .andExpect(invalidInput());
    }

    @Test
    void 본문의_UUID_형식_오류는_400() throws Exception {
        postJson("{\"status\":\"OPEN\",\"id\":\"abc\",\"name\":\"a\"}")
                .andExpect(invalidInput())
                .andExpect(jsonPath("$.message", containsString("id")));
    }

    @Test
    void 본문_없음은_400() throws Exception {
        mockMvc.perform(post("/test/items").contentType(MediaType.APPLICATION_JSON))
                .andExpect(invalidInput());
    }

    @Test
    void Valid_검증_실패는_400() throws Exception {
        postJson("{\"status\":\"OPEN\",\"id\":\"" + UUID.randomUUID() + "\",\"name\":\"\"}")
                .andExpect(invalidInput())
                .andExpect(jsonPath("$.message", containsString("name")));
    }

    @Test
    void 경로의_UUID_형식_오류는_400() throws Exception {
        mockMvc.perform(get("/test/items/abc"))
                .andExpect(invalidInput())
                .andExpect(jsonPath("$.message", containsString("id")));
    }

    @Test
    void 필수_쿼리_파라미터_누락은_400() throws Exception {
        mockMvc.perform(get("/test/search"))
                .andExpect(invalidInput())
                .andExpect(jsonPath("$.message", containsString("keyword")));
    }

    @Test
    void 필수_헤더_누락은_400() throws Exception {
        mockMvc.perform(get("/test/header"))
                .andExpect(invalidInput())
                .andExpect(jsonPath("$.message", containsString("X-Test")));
    }

    // ---------- 그 외 상태 코드 ----------

    @Test
    void 없는_URL은_404() throws Exception {
        mockMvc.perform(get("/test/not-exists"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GLOBAL_NOT_FOUND"))
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void 지원하지_않는_메서드는_405() throws Exception {
        mockMvc.perform(get("/test/items"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("GLOBAL_METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void JSON이_아닌_Content_Type은_415() throws Exception {
        mockMvc.perform(post("/test/items").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void 업무_오류는_오류_코드에_정의된_상태로_나간다() throws Exception {
        mockMvc.perform(get("/test/business"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GLOBAL_CONFLICT"));
    }

    @Test
    @DisplayName("원격 업무 오류는 원래 상태와 본문으로 나간다")
    void remoteBusinessErrorKeepsResponse() throws Exception {
        mockMvc.perform(get("/test/remote-business"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_X"))
                .andExpect(jsonPath("$.message").value("m"))
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void 처리하지_못한_예외만_500() throws Exception {
        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("GLOBAL_INTERNAL_ERROR"))
                .andExpect(jsonPath("$.retryable").value(true));
    }

    // ---------- helpers ----------

    private ResultActions postJson(String body) throws Exception {
        return mockMvc.perform(post("/test/items").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static org.springframework.test.web.servlet.ResultMatcher invalidInput() {
        return result -> {
            status().isBadRequest().match(result);
            jsonPath("$.code").value("GLOBAL_INVALID_INPUT").match(result);
            jsonPath("$.retryable").value(false).match(result);
        };
    }

    // ---------- 테스트 전용 컨트롤러 ----------

    enum TestStatus { OPEN, CLOSED }

    record TestBody(@NotNull TestStatus status, @NotNull UUID id, @NotBlank String name) {}

    @RestController
    static class TestController {

        @PostMapping("/test/items")
        void create(@Valid @RequestBody TestBody body) {
        }

        @GetMapping("/test/items/{id}")
        void get(@PathVariable("id") UUID id) {
        }

        @GetMapping("/test/search")
        void search(@RequestParam("keyword") String keyword) {
        }

        @GetMapping("/test/header")
        void header(@RequestHeader("X-Test") String value) {
        }

        @GetMapping("/test/business")
        void business() {
            throw new BusinessException(GlobalErrorCode.CONFLICT);
        }

        @GetMapping("/test/remote-business")
        void remoteBusiness() {
            throw new RemoteBusinessException(HttpStatus.FORBIDDEN, "COMMON_X", "m", false);
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new IllegalStateException("boom");
        }
    }
}
