package com.weave.project.dto;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.ProjectStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A-06 프로젝트 상세.
 * 다른 파트 숫자가 아직 연결되지 않은 값은 null이다.
 */
public record ProjectDetailResponse(
        UUID projectId,
        String customerName,
        String projectName,
        String companyRoleName,
        List<ProjectManager> projectManagers,
        BigDecimal contractAmount,
        ContractType contractType,
        ProjectStatus projectStatus,
        LocalDate startDate,
        LocalDate endDate,
        String projectCurrency,
        OffsetDateTime createdAt,
        UUID createdBy,
        CurrentBaseline currentBaseline,
        CurrentRateCard currentRateCard,
        CumulativeImpact cumulativeImpact,
        RequestStatus requestStatus,
        Summary summary,
        String projectDescription,
        RateCardIssue rateCardIssue
) {
    public static ProjectDetailResponse of(
            Project p,
            List<ProjectManager> projectManagers,
            Baseline baseline,
            RateCardResponse rateCard,
            CumulativeImpact impact,
            RequestStatus requestStatus,
            Summary summary,
            RateCardIssue rateCardIssue
    ) {
        return new ProjectDetailResponse(
                p.getProjectId(),
                p.getCustomerName(),
                p.getProjectName(),
                p.getCompanyRoleName(),
                projectManagers,
                p.getContractAmount(),
                p.getContractType(),
                p.getProjectStatus(),
                p.getStartDate(),
                p.getEndDate(),
                p.getProjectCurrency(),
                p.getCreatedAt(),
                p.getCreatedBy(),
                baseline == null ? null : new CurrentBaseline(
                        baseline.getBaselineId(),
                        baseline.getBaselineVersionNo(),
                        baseline.getBaselineEffectiveDate()
                ),
                rateCard == null ? null : new CurrentRateCard(
                        rateCard.rateCardVersionId(),
                        rateCard.rateCardVersionNo()
                ),
                impact,
                requestStatus,
                summary,
                p.getProjectDescription(),
                rateCardIssue
        );
    }

    public record ProjectManager(UUID companyMemberId, String memberName) {
    }

    public record CurrentBaseline(
            UUID baselineId,
            Integer baselineVersionNo,
            LocalDate baselineEffectiveDate
    ) {
    }

    public record RateCardIssue(String code, String message) {
    }

    public record CurrentRateCard(UUID rateCardVersionId, Integer rateCardVersionNo) {
    }

    /** 확정 요청 기준 추가 공수·추가 비용·일정 영향. */
    public record CumulativeImpact(
            BigDecimal additionalMd,
            BigDecimal additionalAmount,
            Integer scheduleImpactDays
    ) {
        public static CumulativeImpact notConnected() {
            return new CumulativeImpact(null, null, null);
        }
    }

    public record RequestStatus(
            Long needsReview,
            Long internalReview,
            Long customerNegotiation,
            long openCount,
            long totalCount,
            // openCount를 변경요청·문의·일정으로 나눈 수 (#147). 이전 change-service면 null
            Long openChangeCount,
            Long openInquiryCount
    ) {
        public RequestStatus(Long needsReview, Long internalReview, Long customerNegotiation, long openCount, long totalCount) {
            this(needsReview, internalReview, customerNegotiation, openCount, totalCount, null, null);
        }
    }

    public record Summary(
            long changeRequestCount,
            BigDecimal agreedAmount,
            BigDecimal billedAmount,
            BigDecimal pendingBillingAmount
    ) {
        public static Summary empty() {
            return new Summary(
                    0,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO
            );
        }
    }
}