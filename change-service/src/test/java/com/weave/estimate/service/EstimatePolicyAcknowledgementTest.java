package com.weave.estimate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.dto.CalculationDtos.AdjustmentsInput;
import com.weave.estimate.dto.CalculationDtos.CalculationRequest;
import com.weave.estimate.dto.CalculationDtos.LineInput;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.global.exception.BusinessException;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** PM 금액 확정: 합성 정책만 남은 잠정 견적은 확인 기록이 있을 때만 통과한다. */
class EstimatePolicyAcknowledgementTest {
    private final UUID projectId = UUID.randomUUID();
    private final UUID rateCardId = UUID.randomUUID();
    private final EstimateProjectGateway projects = mock(EstimateProjectGateway.class);
    private final EstimateCalculationService service = new EstimateCalculationService(projects,
            new CalcPolicyProperties("SYNTHETIC", true, new BigDecimal("0.10"), "HALF_UP", null, null, true),
            Clock.fixed(Instant.parse("2026-12-17T03:00:00Z"), ZoneOffset.UTC));
    private final ObjectMapper mapper = new ObjectMapper();

    private ObjectNode pricing(String expensesState) {
        var card = new RateCardSnapshot(rateCardId, new BigDecimal("8"),
                List.of(new RoleRate("BE", new BigDecimal("500000"), new BigDecimal("700000"))));
        when(projects.findRateCardById(projectId, rateCardId)).thenReturn(Optional.of(card));
        when(projects.findCurrentRateCard(projectId)).thenReturn(Optional.of(card));
        var calc = service.calculate(new CalculationRequest(rateCardId.toString(), projectId.toString(),
                List.of(new LineInput("L1", "BE", BigDecimal.ONE, null, null)),
                new AdjustmentsInput(expensesState, null, null, null), null));
        var node = (ObjectNode) mapper.valueToTree(calc.pricing());
        calc.snapshot().forEach((k, v) -> node.set(k, mapper.valueToTree(v)));
        return node;
    }

    @Test
    void syntheticPolicyBlocksUntilAcknowledged() {
        var p = pricing("CONFIRMED_NONE");
        assertThat(EstimateCalculationService.onlyPolicyPending(p)).isTrue();
        assertThatThrownBy(() -> service.assertCurrent(p))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(EstimateErrorCode.CALCULATION_CONFIRMATION_REQUIRED));
        service.assertCurrent(p, true);
    }

    @Test
    void acknowledgementCannotSkipMissingExpenses() {
        var p = pricing("NOT_ENTERED");
        assertThat(EstimateCalculationService.onlyPolicyPending(p)).isFalse();
        assertThatThrownBy(() -> service.assertCurrent(p, true))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(EstimateErrorCode.CALCULATION_CONFIRMATION_REQUIRED));
    }
}
