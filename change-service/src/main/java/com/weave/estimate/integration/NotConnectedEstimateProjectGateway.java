package com.weave.estimate.integration;

import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedEstimateProjectGateway implements EstimateProjectGateway {
    private BusinessException unavailable() { return new BusinessException(EstimateErrorCode.EXTERNAL_NOT_CONNECTED); }
    public Optional<RateCardSnapshot> findRateCardById(UUID project, UUID rateCard) { throw unavailable(); }
    public Optional<RateCardSnapshot> findCurrentRateCard(UUID project) { throw unavailable(); }
    public Optional<RateCardSnapshot> findRateCardByRoleRateId(UUID roleRate) { throw unavailable(); }
    public List<JobRoleView> getJobRolesByProject(UUID project) { throw unavailable(); }
    public void assertImpactWorkbookCurrent(UUID project, UUID version, String sha256) { throw unavailable(); }
    public java.util.Map<java.util.UUID, ProjectLabel> getProjectLabels(java.util.Collection<java.util.UUID> ids) { throw unavailable(); }
    public java.util.Optional<Integer> findBaselineVersionNo(java.util.UUID projectId, java.util.UUID baselineId) { throw unavailable(); }
    public java.util.List<AppliedRateVersion> findAppliedRateVersions(java.util.UUID projectId, java.util.Collection<java.util.UUID> ids) { throw unavailable(); }
}
