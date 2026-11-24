package com.weave.integration.change;

import com.weave.estimate.integration.EstimateProjectGateway.JobRoleView;
import com.weave.estimate.integration.EstimateProjectGateway.RoleRate;
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.facade.ProjectFacade;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class FacadeEstimateProjectGatewayTest {
    private final ProjectFacade projects = mock(ProjectFacade.class);
    private final FacadeEstimateProjectGateway gateway = new FacadeEstimateProjectGateway(projects);
    private final UUID project = UUID.randomUUID();
    private final UUID cardId = UUID.randomUUID();
    private final UUID rateId = UUID.randomUUID();
    private final UUID roleId = UUID.randomUUID();

    @Test
    void allRateCardLookupsPreserveIdsRolesAndExactMonetaryValues() {
        var cost = new BigDecimal("400000.1250");
        var price = new BigDecimal("600000.5000");
        var card = new RateCardResponse(cardId, 1, null, new BigDecimal("7.5"), "KRW",
                List.of(new RoleRateResponse(rateId, roleId, JobRoleCode.BE, "백엔드", cost, price)), null, null);
        when(projects.findRateCardById(project, cardId)).thenReturn(Optional.of(card));
        when(projects.findCurrentRateCard(project)).thenReturn(Optional.of(card));
        when(projects.findRateCardByRoleRateId(rateId)).thenReturn(Optional.of(card));

        var snapshot = gateway.findRateCardById(project, cardId).orElseThrow();

        assertThat(snapshot.rateCardVersionId()).isEqualTo(cardId);
        assertThat(snapshot.hoursPerMd()).isEqualTo(new BigDecimal("7.5"));
        assertThat(snapshot.roleRates()).containsExactly(new RoleRate(rateId, roleId, "BE", "백엔드", cost, price));
        assertThat(gateway.findCurrentRateCard(project)).contains(snapshot);
        assertThat(gateway.findRateCardByRoleRateId(rateId)).contains(snapshot);
        verify(projects).findRateCardById(project, cardId);
    }

    @Test
    void missingCardsAreNotReplacedWithAnotherCard() {
        assertThat(gateway.findRateCardById(project, cardId)).isEmpty();
        verify(projects, never()).findCurrentRateCard(any());
    }

    @Test
    void jobRoleCodeIsMappedWithoutLosingMissingCode() {
        var missing = UUID.randomUUID();
        when(projects.getJobRolesByProject(project)).thenReturn(List.of(
                new JobRoleResponse(roleId, JobRoleCode.BE, "백엔드"),
                new JobRoleResponse(missing, null, "미정")));
        assertThat(gateway.getJobRolesByProject(project)).containsExactly(
                new JobRoleView(roleId, "BE", "백엔드"), new JobRoleView(missing, null, "미정"));
    }
}
