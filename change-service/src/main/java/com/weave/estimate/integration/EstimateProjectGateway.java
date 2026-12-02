package com.weave.estimate.integration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Collection;
import java.util.Map;
import com.weave.estimate.dto.RateGrade;

/** 견적 계산에 필요한 단가 정보만 전달하는 변경 처리 소유 계약. */
public interface EstimateProjectGateway {
    Optional<RateCardSnapshot> findRateCardById(UUID projectId, UUID rateCardVersionId);

    Optional<RateCardSnapshot> findCurrentRateCard(UUID projectId);

    Optional<RateCardSnapshot> findRateCardByRoleRateId(UUID roleRateId);

    List<JobRoleView> getJobRolesByProject(UUID projectId);

    void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256);
    Map<UUID, ProjectLabel> getProjectLabels(Collection<UUID> projectIds);
    Optional<Integer> findBaselineVersionNo(UUID projectId, UUID baselineId);
    List<AppliedRateVersion> findAppliedRateVersions(UUID projectId, Collection<UUID> roleRateIds);

    record RateCardSnapshot(UUID rateCardVersionId, BigDecimal hoursPerMd, List<RoleRate> roleRates) {}

    record RoleRate(UUID roleRateId, UUID jobRoleId, String jobRoleCode, String jobRoleName,
                    BigDecimal internalRate, BigDecimal sellingRate, RateGrade grade) {
        public RoleRate(UUID roleRateId, UUID jobRoleId, String jobRoleCode, String jobRoleName,
                        BigDecimal internalRate, BigDecimal sellingRate) {
            this(roleRateId, jobRoleId, jobRoleCode, jobRoleName, internalRate, sellingRate, RateGrade.UNSPECIFIED);
        }
        public RoleRate(String jobRoleCode, BigDecimal internalRate, BigDecimal sellingRate) {
            this(null, null, jobRoleCode, null, internalRate, sellingRate, RateGrade.UNSPECIFIED);
        }
    }

    record JobRoleView(UUID jobRoleId, String jobRoleCode, String jobRoleName) {}
    record ProjectLabel(UUID projectId, String projectName, String customerName) {}
    record AppliedRateVersion(UUID roleRateId, UUID versionId, Integer versionNo) {}
}
