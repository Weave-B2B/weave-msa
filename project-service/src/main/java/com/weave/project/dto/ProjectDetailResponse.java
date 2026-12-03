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
 * A-06 프로젝트 상세 — 화면 상단(이름·고객사·회사의 역할·기간)과 요약 카드(누적 변경 영향·요청 현황).
 * 다른 파트 숫자가 아직 연결되지 않은 값은 null이다 (0과 구분).
 */
public record ProjectDetailResponse(
        UUID projectId,
        String customerName,
        String projectName,
        String companyRoleName,
        /** 담당 PM (G 프로젝트 멤버 중 PM) */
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
        /** 화면 "누적 변경 영향" (추가 공수·추가 비용·일정 영향) */
        CumulativeImpact cumulativeImpact,
        /** 화면 "요청 현황" (확인 필요·내부 검토·고객 협의) */
        RequestStatus requestStatus,
        Summary summary,
        RateCardIssue rateCardIssue
) {
    public static ProjectDetailResponse of(Project p, List<ProjectManager> projectManagers, Baseline baseline,
                                           RateCardResponse rateCard, CumulativeImpact impact,
                                           RequestStatus requestStatus, Summary summary, RateCardIssue rateCardIssue) {
        return new ProjectDetailResponse(p.getProjectId(), p.getCustomerName(), p.getProjectName(),
                p.getCompanyRoleName(), projectManagers, p.getContractAmount(),
                p.getContractType(), p.getProjectStatus(), p.getStartDate(), p.getEndDate(), p.getProjectCurrency(),
                p.getCreatedAt(), p.getCreatedBy(),
                baseline == null ? null : new CurrentBaseline(baseline.getBaselineId(), baseline.getBaselineVersionNo(),
                        baseline.getBaselineEffectiveDate()),
                rateCard == null ? null : new CurrentRateCard(rateCard.rateCardVersionId(), rateCard.rateCardVersionNo()),
                impact, requestStatus, summary, rateCardIssue);
    }

    public record ProjectManager(UUID companyMemberId, String memberName) {
    }

    public record CurrentBaseline(UUID baselineId, Integer baselineVersionNo, LocalDate baselineEffectiveDate) {
    }

    public record RateCardIssue(String code, String message) {}

    public record CurrentRateCard(UUID rateCardVersionId, Integer rateCardVersionNo) {
    }

    /** 확정 요청 기준 추가 공수(MD)·추가 비용·일정 영향(일). D·E 연결 전에는 모두 null */
    public record CumulativeImpact(BigDecimal additionalMd, BigDecimal additionalAmount, Integer scheduleImpactDays) {
        public static CumulativeImpact notConnected() {
            return new CumulativeImpact(null, null, null);
        }
    }

    /** 확인 필요·내부 검토·고객 협의는 B·E 상태별 건수 연결 전에는 null. 전체·진행 중 건수는 B에서 받는다 */
    public record RequestStatus(Long needsReview, Long internalReview, Long customerNegotiation,
                                long openCount, long totalCount) {
    }

    /** B의 변경요청 집계를 포함한다. 금액 집계는 E/F의 프로젝트 단위 계약이 추가되면 채운다. */
    public record Summary(long changeRequestCount, BigDecimal agreedAmount, BigDecimal billedAmount,
                          BigDecimal pendingBillingAmount) {
        public static Summary empty() {
            return new Summary(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }
}
