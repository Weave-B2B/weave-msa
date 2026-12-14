package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardVersion;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.exception.RateCardUnitMismatchException;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.ProjectRepository;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EffectiveRateCardPublicViewTest {
    private final UUID projectId = UUID.randomUUID();
    private final UUID snapshotId = UUID.randomUUID();
    private final CurrentMember member = mock(CurrentMember.class);
    private final Project project = mock(Project.class);
    private final ProjectAccessChecker access = mock(ProjectAccessChecker.class);
    private final ProjectFacade facade = mock(ProjectFacade.class);
    private final EffectiveRateCardSnapshotService snapshots = mock(EffectiveRateCardSnapshotService.class);
    private final RateCardVersionRepository versions = mock(RateCardVersionRepository.class);
    private final RateCardResponse card = new RateCardResponse(snapshotId, 2, LocalDate.now(), BigDecimal.valueOf(8),
            "KRW", List.of(), null, UUID.randomUUID());

    private RateCardService rates() {
        return new RateCardService(versions, mock(RoleRateRepository.class), mock(JobRoleRepository.class), access,
                mock(CompanyRateCardService.class), facade, snapshots);
    }

    @Test void publicCurrentAndSnapshotDetailUseEffectiveCard() {
        when(access.getProjectAsMember(projectId, member)).thenReturn(project);
        when(facade.findCurrentRateCard(projectId)).thenReturn(Optional.of(card));
        when(snapshots.findForProject(projectId, snapshotId)).thenReturn(Optional.of(card));
        assertThat(rates().getCurrent(projectId, member).currentRateCard()).isEqualTo(card);
        assertThat(rates().get(projectId, snapshotId, member)).isEqualTo(card);
        verify(versions, never()).findByRateCardVersionIdAndProject(any(), any());
    }

    @Test void existingOverrideHistoryRemainsReadable() {
        UUID historicalId = UUID.randomUUID();
        var version = mock(RateCardVersion.class);
        when(version.getRateCardVersionId()).thenReturn(historicalId);
        when(version.getRateCardVersionNo()).thenReturn(1);
        when(access.getProjectAsMember(projectId, member)).thenReturn(project);
        when(snapshots.findForProject(projectId, historicalId)).thenReturn(Optional.empty());
        when(versions.findByRateCardVersionIdAndProject(historicalId, project)).thenReturn(Optional.of(version));
        assertThat(rates().get(projectId, historicalId, member).rateCardVersionId()).isEqualTo(historicalId);
    }

    @Test void projectDetailReportsIncompatibleUnitsWithoutHidingProject() {
        when(access.getProject(projectId, member)).thenReturn(project);
        when(facade.findCurrentRateCard(projectId)).thenThrow(new RateCardUnitMismatchException(
                ProjectErrorCode.RATE_CARD_UNIT_MISMATCH, "단가 기준 시간이 다릅니다."));
        var identity = mock(ProjectIdentityGateway.class);
        when(identity.getProjectManagers(any())).thenReturn(Map.of());
        var requests = mock(ProjectChangeRequestGateway.class);
        when(requests.countChangeRequests(any())).thenReturn(Map.of());
        var service = new ProjectService(mock(ProjectRepository.class), mock(BaselineRepository.class), facade, access, identity, requests, com.weave.testing.ReadTransactionTestSupport.manager());
        var result = service.get(projectId, member);
        assertThat(result.currentRateCard()).isNull();
        assertThat(result.rateCardIssue().code()).isEqualTo("PROJECT_RATE_CARD_UNIT_MISMATCH");
        assertThat(result.rateCardIssue().message()).contains("기준 시간");
    }

    @Test void projectDetailUsesSameEffectiveCardEvenWithoutProjectOverride() {
        when(access.getProject(projectId, member)).thenReturn(project);
        when(facade.findCurrentRateCard(projectId)).thenReturn(Optional.of(card));
        var baseline = mock(BaselineRepository.class);
        when(baseline.findFirstByProjectAndBaselineStatus(any(), any())).thenReturn(Optional.empty());
        var identity = mock(ProjectIdentityGateway.class);
        when(identity.getProjectManagers(any())).thenReturn(Map.of());
        var requests = mock(ProjectChangeRequestGateway.class);
        when(requests.countChangeRequests(any())).thenReturn(Map.of());
        var service = new ProjectService(mock(ProjectRepository.class), baseline, facade, access, identity, requests, com.weave.testing.ReadTransactionTestSupport.manager());
        assertThat(service.get(projectId, member).currentRateCard().rateCardVersionId()).isEqualTo(snapshotId);
    }
}
