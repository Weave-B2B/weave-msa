package com.weave.project.dto;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.ProjectStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A-06 프로젝트 상세 */
public record ProjectDetailResponse(
        UUID projectId,
        String customerName,
        String projectName,
        ContractType contractType,
        ProjectStatus projectStatus,
        LocalDate startDate,
        LocalDate endDate,
        String projectCurrency,
        OffsetDateTime createdAt,
        UUID createdBy,
        CurrentBaseline currentBaseline,
        CurrentRateCard currentRateCard,
        Summary summary
) {
    public static ProjectDetailResponse of(Project p, Baseline baseline, RateCardVersion rateCard, Summary summary) {
        return new ProjectDetailResponse(p.getProjectId(), p.getCustomerName(), p.getProjectName(),
                p.getContractType(), p.getProjectStatus(), p.getStartDate(), p.getEndDate(), p.getProjectCurrency(),
                p.getCreatedAt(), p.getCreatedBy(),
                baseline == null ? null : new CurrentBaseline(baseline.getBaselineId(), baseline.getBaselineVersionNo(),
                        baseline.getBaselineEffectiveDate()),
                rateCard == null ? null : new CurrentRateCard(rateCard.getRateCardVersionId(), rateCard.getRateCardVersionNo()),
                summary);
    }

    public record CurrentBaseline(UUID baselineId, Integer baselineVersionNo, LocalDate baselineEffectiveDate) {
    }

    public record CurrentRateCard(UUID rateCardVersionId, Integer rateCardVersionNo) {
    }

    /** B의 변경요청 집계를 포함한다. 금액 집계는 E/F의 프로젝트 단위 계약이 추가되면 채운다. */
    public record Summary(long changeRequestCount, BigDecimal agreedAmount, BigDecimal billedAmount,
                          BigDecimal pendingBillingAmount) {
        public static Summary empty() {
            return new Summary(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }
}
