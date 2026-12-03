package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.dto.RateGrade;
import com.weave.project.entity.enums.JobRoleCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EffectiveRateRowsTest {
    private RoleRateResponse rate(JobRoleCode code, RateGrade grade, int value) {
        return new RoleRateResponse(UUID.randomUUID(), UUID.randomUUID(), code, code.name(),
                BigDecimal.valueOf(value), BigDecimal.valueOf(value), grade);
    }

    @Test
    void projectOverridesOnlyTheSameRoleAndGrade() {
        var feJunior = rate(JobRoleCode.FE, RateGrade.JUNIOR, 33);
        var feSenior = rate(JobRoleCode.FE, RateGrade.SENIOR, 60);
        var be = rate(JobRoleCode.BE, RateGrade.JUNIOR, 33);
        var special = rate(JobRoleCode.FE, RateGrade.JUNIOR, 36);
        var rows = EffectiveRateRows.merge(List.of(feJunior, feSenior, be), List.of(special));
        assertThat(rows).containsExactlyInAnyOrder(
                new EffectiveRateRows.Row(special, EffectiveRateRows.Source.PROJECT),
                new EffectiveRateRows.Row(feSenior, EffectiveRateRows.Source.ORGANIZATION),
                new EffectiveRateRows.Row(be, EffectiveRateRows.Source.ORGANIZATION));
    }

    @Test
    void doesNotGuessMissingGradesAndRejectsDuplicateRows() {
        var junior = rate(JobRoleCode.FE, RateGrade.JUNIOR, 33);
        assertThat(EffectiveRateRows.merge(List.of(junior), List.of())).hasSize(1);
        assertThatThrownBy(() -> EffectiveRateRows.merge(List.of(junior, junior), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
