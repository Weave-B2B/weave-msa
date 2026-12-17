package com.weave.run;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.estimate.facade.EstimateFacade;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * AI Server 계약 테스트용 실제 Backend 기동기. 프로젝트/변경요청/멤버 시드 없이 Run API를 호출해 볼 수 있도록
 * 외부 권한·요청·견적 모듈 경계만 스텁으로 바꾸고 나머지(Jackson, 필터, 인터셉터, JPA, Postgres)는 실제 구성을 쓴다.
 *
 * WEAVE_CONTRACT_SERVER=true 일 때만 실행. 포트 18089, 서비스 토큰 contract-token.
 * 아래 STOP_FILE이 생기거나 30분이 지나면 종료한다. 테스트가 만든 Run은 DB에 남는다(새 Run 테이블만).
 */
@SpringBootTest(classes = ChangeServiceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"server.address=127.0.0.1", "server.port=18089", "app.internal.service-token=contract-token",
                "app.ai.continuation-recovery-enabled=false", "app.sqs.enabled=false", "app.ai.base-url=http://127.0.0.1:9"})
@EnabledIfEnvironmentVariable(named = "WEAVE_CONTRACT_SERVER", matches = "true")
class ContractServerLauncherTest {

    static final UUID PROJECT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final Path STOP_FILE = Path.of(System.getenv().getOrDefault("WEAVE_CONTRACT_STOP_FILE",
            Path.of(System.getProperty("java.io.tmpdir"), "weave-contract-server.stop").toString()));

    @DynamicPropertySource
    static void isolatedPort(DynamicPropertyRegistry properties) {
        properties.add("server.port", () -> System.getenv().getOrDefault("WEAVE_CONTRACT_SERVER_PORT", "18089"));
    }

    @MockitoBean
    private RunAuthorizationGateway runAuthorizationGateway;
    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;

    @MockitoBean
    private EstimateFacade estimateFacade;

    @Test
    void serve() throws Exception {
        Files.deleteIfExists(STOP_FILE);
        when(changeRequestFacade.getCurrentReviewItems(any())).thenAnswer(inv ->
                new CurrentReviewItems(inv.getArgument(0), PROJECT_ID, UUID.randomUUID(), List.of()));
        long hours = 24L;
        String envHours = System.getenv("WEAVE_CONTRACT_SERVER_HOURS");
        if (envHours != null && !envHours.isBlank()) {
            try { hours = Long.parseLong(envHours.trim()); } catch (NumberFormatException ignored) {}
        }
        long deadline = System.currentTimeMillis() + hours * 60 * 60 * 1000L;
        while (System.currentTimeMillis() < deadline && !Files.exists(STOP_FILE)) {
            Thread.sleep(500);
        }
    }
}
