package com.weave.change.integration;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 변경 요청·합의가 필요로 하는 프로젝트 계약. 기준선 생성은 현재 동기 트랜잭션을 유지한다. */
public interface ChangeProjectGateway {
    void requireProject(UUID projectId);
    void validateRequestAttachments(UUID projectId, Collection<UUID> fileObjectIds);
    Map<UUID, FileSummary> getFileSummaries(Collection<UUID> fileObjectIds);
    Optional<ProjectMembershipContext> findMembershipContext(UUID projectId);
    boolean hasActiveBaseline(UUID projectId);
    UUID getCurrentBaselineId(UUID projectId);
    void validateAgreementEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds);
    void validateAgreementReferences(UUID projectId, UUID baselineId, UUID documentVersionId);
    BaselineCreationResult createBaselineFromAgreement(AgreementBaselineCommand command);
    Map<UUID, ProjectLabel> getProjectLabels(Collection<UUID> projectIds);
    String getBaselineContractReferences(UUID projectId, UUID baselineId);
    Optional<Integer> findBaselineVersionNo(UUID projectId, UUID baselineId);
    java.util.List<AppliedRateVersion> findAppliedRateVersions(UUID projectId, Collection<UUID> roleRateIds);
    BaselineSummary getBaselineSummary(UUID baselineId);

    record FileSummary(UUID fileObjectId, String fileName, long fileSize, String contentType) {}
    record ProjectMembershipContext(UUID projectId, UUID companyId) {}
    record AgreementBaselineCommand(UUID projectId, UUID previousBaselineId, UUID changeAgreementId,
                                    UUID agreementDocumentVersionId, LocalDate baselineEffectiveDate,
                                    String changeReason, UUID requestedBy) {}
    record BaselineCreationResult(UUID baselineId, int baselineVersionNo, UUID previousBaselineId,
                                  UUID documentVersionId, OffsetDateTime createdAt) {}
    record BaselineChangedEvent(UUID projectId, UUID previousBaselineId, UUID newBaselineId,
                                Integer newBaselineVersionNo, UUID changedBy, OffsetDateTime changedAt) {}
    record ProjectLabel(UUID projectId, String projectName, String customerName) {}
    record AppliedRateVersion(UUID roleRateId, UUID versionId, Integer versionNo) {}
    record BaselineSummary(UUID baselineId, java.time.LocalDate baselineEffectiveDate) {}
}
