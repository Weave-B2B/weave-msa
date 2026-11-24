package com.weave.estimate.integration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 견적 계산에 필요한 단가 정보만 전달하는 변경 처리 소유 계약. */
public interface EstimateProjectGateway {
    Optional<RateCardSnapshot> findRateCardById(UUID projectId, UUID rateCardVersionId);

    Optional<RateCardSnapshot> findCurrentRateCard(UUID projectId);

    Optional<RateCardSnapshot> findRateCardByRoleRateId(UUID roleRateId);

    List<JobRoleView> getJobRolesByProject(UUID projectId);

    void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256);

    record RateCardSnapshot(UUID rateCardVersionId, BigDecimal hoursPerMd, List<RoleRate> roleRates) {}

    record RoleRate(UUID roleRateId, UUID jobRoleId, String jobRoleCode, String jobRoleName,
                    BigDecimal internalRate, BigDecimal sellingRate) {
        public RoleRate(String jobRoleCode, BigDecimal internalRate, BigDecimal sellingRate) {
            this(null, null, jobRoleCode, null, internalRate, sellingRate);
        }
    }

    record JobRoleView(UUID jobRoleId, String jobRoleCode, String jobRoleName) {}
}
