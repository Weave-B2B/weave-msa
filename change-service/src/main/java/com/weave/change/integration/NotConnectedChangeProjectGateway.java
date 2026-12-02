package com.weave.change.integration;

import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedChangeProjectGateway implements ChangeProjectGateway {
    private BusinessException unavailable() { return new BusinessException(ChangeRequestErrorCode.EXTERNAL_NOT_CONNECTED); }
    public void requireProject(UUID id) { throw unavailable(); }
    public void validateRequestAttachments(UUID id, Collection<UUID> ids) { throw unavailable(); }
    public Map<UUID, FileSummary> getFileSummaries(Collection<UUID> ids) { throw unavailable(); }
    public Optional<ProjectMembershipContext> findMembershipContext(UUID id) { throw unavailable(); }
    public boolean hasActiveBaseline(UUID id) { throw unavailable(); }
    public UUID getCurrentBaselineId(UUID id) { throw unavailable(); }
    public void validateAgreementEvidenceFiles(UUID id, Collection<UUID> ids) { throw unavailable(); }
    public void validateAgreementReferences(UUID id, UUID baseline, UUID version) { throw unavailable(); }
    public BaselineCreationResult createBaselineFromAgreement(AgreementBaselineCommand command) { throw unavailable(); }
    public Map<UUID, ProjectLabel> getProjectLabels(Collection<UUID> ids) { throw unavailable(); }
    public String getBaselineContractReferences(UUID projectId, UUID baselineId) { throw unavailable(); }
    public Optional<Integer> findBaselineVersionNo(UUID projectId, UUID baselineId) { throw unavailable(); }
    public java.util.List<AppliedRateVersion> findAppliedRateVersions(UUID projectId, Collection<UUID> ids) { throw unavailable(); }
    public BaselineSummary getBaselineSummary(UUID baselineId) { throw unavailable(); }
}
