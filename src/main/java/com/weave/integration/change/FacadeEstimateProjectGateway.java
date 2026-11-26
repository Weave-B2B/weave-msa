package com.weave.integration.change;

import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.facade.ProjectFacade;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

/** 루트 앱 전용 연결 구현. 프로젝트 enum·DTO는 여기서 변경 처리 소유 타입으로 변환한다. */
@Component
@Primary
@RequiredArgsConstructor
public class FacadeEstimateProjectGateway implements EstimateProjectGateway {
    private final ProjectFacade projectFacade;

    @Override
    public Optional<RateCardSnapshot> findRateCardById(UUID projectId, UUID rateCardVersionId) {
        return projectFacade.findRateCardById(projectId, rateCardVersionId).map(this::snapshot);
    }

    @Override
    public Optional<RateCardSnapshot> findCurrentRateCard(UUID projectId) {
        return projectFacade.findCurrentRateCard(projectId).map(this::snapshot);
    }

    @Override
    public Optional<RateCardSnapshot> findRateCardByRoleRateId(UUID roleRateId) {
        return projectFacade.findRateCardByRoleRateId(roleRateId).map(this::snapshot);
    }

    @Override
    public List<JobRoleView> getJobRolesByProject(UUID projectId) {
        return projectFacade.getJobRolesByProject(projectId).stream().map(role -> new JobRoleView(
                role.jobRoleId(), role.jobRoleCode() == null ? null : role.jobRoleCode().name(),
                role.jobRoleName())).toList();
    }

    @Override
    public void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256) {
        projectFacade.assertImpactWorkbookCurrent(projectId, documentVersionId, sha256);
    }

    private RateCardSnapshot snapshot(RateCardResponse card) {
        return new RateCardSnapshot(card.rateCardVersionId(), card.hoursPerMd(), card.roleRates().stream()
                .map(rate -> new RoleRate(rate.roleRateId(), rate.jobRoleId(),
                        rate.jobRoleCode() == null ? null : rate.jobRoleCode().name(), rate.jobRoleName(),
                        rate.internalRate(), rate.sellingRate()))
                .toList());
    }
}
