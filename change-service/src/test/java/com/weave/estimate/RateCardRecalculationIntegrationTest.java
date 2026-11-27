package com.weave.estimate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.dto.CalculationDtos.AdjustmentsInput;
import com.weave.estimate.dto.CalculationDtos.CalculationRequest;
import com.weave.estimate.dto.CalculationDtos.LineInput;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.estimate.service.EstimateCalculationService;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.util.BusinessTime;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunDtos.CommitResultRequest;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.StartAgentRequest;
import com.weave.run.dto.RunDtos.UpdateCalculationContextRequest;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunInput;
import com.weave.run.entity.RunStatus;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.integration.RunProjectGateway;
import com.weave.run.repository.RunInputRepository;
import com.weave.run.service.RunStateService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@DataJpaTest
@org.springframework.test.context.ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({EstimateCalculationService.class, RunStateService.class, RateCardRecalculationIntegrationTest.Config.class})
class RateCardRecalculationIntegrationTest {
    @TestConfiguration
    static class Config {
        @Bean Clock clock() { return Clock.systemUTC(); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean @org.springframework.context.annotation.Primary CalcPolicyProperties calcPolicyProperties() {
            return new CalcPolicyProperties("CONFIRMED", true, new BigDecimal("0.10"), "HALF_UP",
                    new BigDecimal("0.10"), new BigDecimal("6.0"), false);
        }
        @Bean InternalRunProperties internalRunProperties() { return new InternalRunProperties("test-token", 1_048_576); }
    }

    @Autowired EstimateCalculationService calculationService;
    @Autowired RunStateService runStateService;
    @Autowired RunInputRepository runInputRepository;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean EstimateProjectGateway estimateProjects;
    @MockitoBean EstimateAuthorizationGateway estimateAuthorization;
    @MockitoBean RunProjectGateway runProjects;
    @MockitoBean RunAuthorizationGateway runAuthorization;
    @MockitoBean ChangeRequestFacade changeRequests;

    private final UUID projectId = UUID.randomUUID();
    private final UUID v1 = UUID.randomUUID();
    private final UUID v2 = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID otherActor = UUID.randomUUID();
    private final UUID workbookV1 = UUID.randomUUID();
    private final UUID workbookV2 = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        RoleRate be1 = new RoleRate("BE", new BigDecimal("400000"), new BigDecimal("700000"));
        RoleRate be2 = new RoleRate("BE", new BigDecimal("400000"), new BigDecimal("750000"));
        given(estimateProjects.findRateCardById(projectId, v1)).willReturn(Optional.of(new RateCardSnapshot(v1, new BigDecimal("8"), List.of(be1))));
        given(estimateProjects.findRateCardById(projectId, v2)).willReturn(Optional.of(new RateCardSnapshot(v2, new BigDecimal("8"), List.of(be2))));
        given(estimateProjects.findCurrentRateCard(projectId)).willReturn(Optional.of(new RateCardSnapshot(v1, new BigDecimal("8"), List.of(be1))));
        given(runProjects.findRateCardById(projectId, v1)).willReturn(Optional.of(new RunProjectGateway.RateCardView(v1, BusinessTime.today())));
        given(runProjects.findRateCardById(projectId, v2)).willReturn(Optional.of(new RunProjectGateway.RateCardView(v2, BusinessTime.today())));
        given(runProjects.findCurrentImpactWorkbook(projectId)).willReturn(Optional.of(new RunProjectGateway.WorkbookReference(workbookV2, "hash-v2")));
        given(changeRequests.getCurrentReviewItems(org.mockito.ArgumentMatchers.any())).willReturn(
                new CurrentReviewItems(UUID.randomUUID(), projectId, UUID.randomUUID(), List.of()));
        doThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN, "권한 없음"))
                .when(runAuthorization).assertProjectAccess(otherActor, projectId);
    }

    @Test
    void recalculationAndRunContextUseServiceOwnedContracts() throws Exception {
        var request = new CalculationRequest(v1.toString(), projectId.toString(),
                List.of(new LineInput("be-1", "BE", new BigDecimal("2.5"), null, null)),
                new AdjustmentsInput("CONFIRMED_NONE", null, null, null), null);
        var calcV1 = calculationService.calculate(request);
        assertThat(calcV1.pricing().laborPrice()).isEqualTo(1_750_000L);
        ObjectNode v1Pricing = (ObjectNode) objectMapper.valueToTree(calcV1.pricing());
        calcV1.snapshot().forEach((k, v) -> v1Pricing.set(k, objectMapper.valueToTree(v)));
        calculationService.assertCurrent(v1Pricing);

        var calcV2 = calculationService.calculate(new CalculationRequest(v2.toString(), projectId.toString(), request.lines(), request.adjustments(), null));
        assertThat(calcV2.pricing().laborPrice()).isEqualTo(1_875_000L);
        assertThat(calcV2.pricing().laborPrice() - calcV1.pricing().laborPrice()).isEqualTo(125_000L);
        given(estimateProjects.findCurrentRateCard(projectId)).willReturn(Optional.of(new RateCardSnapshot(v2, new BigDecimal("8"),
                List.of(new RoleRate("BE", new BigDecimal("400000"), new BigDecimal("750000"))))));
        assertThatThrownBy(() -> calculationService.assertCurrent(v1Pricing)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("유효 단가표가 변경되었습니다");

        UUID crId = UUID.randomUUID();
        ObjectNode initial = objectMapper.createObjectNode().put("message", "쿠폰 변경");
        var run = runStateService.create(actor, new CreateRunRequest(projectId, crId, initial, v1.toString()));
        long revision = run.stateRevision();
        List<String> upstream = List.of();
        for (AgentType agent : List.of(AgentType.AGENT1, AgentType.AGENT2, AgentType.AGENT3)) {
            revision = runStateService.start(actor, run.runId(), new StartAgentRequest(agent, revision, "start-" + agent)).stateRevision();
            String resultId = agent.wire() + "-r1";
            revision = runStateService.commit(actor, run.runId(), new CommitResultRequest(agent, revision, "commit-" + agent,
                    resultId, ResultExecutionStatus.COMPLETED, upstream, objectMapper.createObjectNode(), RunStatus.RUNNING)).stateRevision();
            upstream = agent == AgentType.AGENT1 ? List.of(resultId) : agent == AgentType.AGENT2 ? List.of("agent1-r1", resultId) : upstream;
        }
        long before = revision;
        assertThatThrownBy(() -> runStateService.updateCalculationContext(otherActor, run.runId(),
                new UpdateCalculationContextRequest(before, "ctx-denied", v2.toString(), workbookV2, "hash-v2", "거부", otherActor)))
                .isInstanceOf(BusinessException.class);
        assertThat(runStateService.getInputs(actor, run.runId()).calculationContextRevision()).isNull();
        var receipt = runStateService.updateCalculationContext(actor, run.runId(),
                new UpdateCalculationContextRequest(revision, "ctx-v2", v2.toString(), workbookV2, "hash-v2", "BE 단가 인상 재산정", actor));
        assertThat(receipt.stateRevision()).isGreaterThan(revision);
        var latest = runStateService.getInputs(actor, run.runId());
        assertThat(latest.rateCardId()).isEqualTo(v2.toString());
        assertThat(latest.calculationContextRevision()).isEqualTo(1);
        assertThat(runInputRepository.findFirstByRunIdAndKindOrderByInputRevisionDesc(run.runId(), RunInput.REQUEST_INPUT).orElseThrow().getPayload()).contains(v1.toString());
        var state = runStateService.get(actor, run.runId());
        assertThat(state.agents().get("agent1").stale()).isFalse();
        assertThat(state.agents().get("agent2").stale()).isFalse();
        assertThat(state.agents().get("agent3").stale()).isTrue();
    }
}
