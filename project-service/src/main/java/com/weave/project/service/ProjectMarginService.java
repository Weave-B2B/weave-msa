package com.weave.project.service;

import com.weave.project.integration.ProjectMarginGateway;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.project.integration.ProjectMarginGateway.FinalizedAgreementAmount;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.ProjectMarginDtos.*;
import com.weave.project.entity.Project;
import com.weave.project.entity.ProjectMarginBasis;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.repository.ProjectMarginBasisRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProjectMarginService {
    private final ProjectAccessChecker access;
    private final ProjectIdentityGateway permissions;
    private final ProjectMarginBasisRepository bases;
    private final ProjectMarginGateway agreements;
    private final ProjectMarginGateway requests;
    private final ProjectMarginGateway estimates;
    private final ProjectMarginGateway orchestration;

    @Transactional
    public Basis saveBasis(UUID projectId, CurrentMember member, SaveBasis request) {
        requireAccess(projectId, member);
        var project = access.getProjectForUpdate(projectId, member);
        if (!supported(project)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "원화 도급 프로젝트만 등록할 수 있습니다.");
        }
        var previous = bases.findFirstByProjectIdOrderByRevisionDesc(projectId).orElse(null);
        long revision = previous == null ? 0 : previous.getRevision();
        if (request.expectedRevision() != revision) {
            throw conflict("프로젝트 마진 기준값이 변경됐습니다. 최신 기준을 다시 확인해 주세요.");
        }
        var finalized = agreements.listFinalizedAmounts(projectId);
        if (!coversFinalized(request.includedAgreementIds(), finalized, request.asOf(), project.getProjectCurrency())) {
            throw conflict("모든 최종 합의가 기준일과 매출·원가에 반영됐는지 확인해 주세요.");
        }
        if (request.asOf().isAfter(BusinessTime.today()) || (previous != null && request.asOf().isBefore(previous.getAsOf()))) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "기준일은 이전 버전 기준일 이상, 오늘 이하여야 합니다.");
        }
        return toBasis(bases.save(ProjectMarginBasis.create(projectId, project.getProjectCurrency(), request.asOf(),
                request.contractRevenue(), request.expectedDirectCost(), request.includedAgreementIds(),
                member.companyMemberId(), BusinessTime.now())));
    }

    /** Project-level budget does not depend on the existence of a change request. */
    @Transactional(readOnly = true)
    public Preview budget(UUID projectId, CurrentMember member) {
        var project = requireAccess(projectId, member);
        var currency = project.getProjectCurrency();
        if (!supported(project)) return preview(Status.UNSUPPORTED_CONTRACT, currency, null, List.of(), null, null);
        var finalized = agreements.listFinalizedAmounts(projectId);
        var stored = bases.findFirstByProjectIdOrderByRevisionDesc(projectId).orElse(null);
        if (stored == null) return preview(Status.BASIS_REQUIRED, currency, null, finalized, null, null);
        var basis = toBasis(stored);
        if (!currency.equals(stored.getCurrency()) || !coversFinalized(basis.includedAgreementIds(), finalized, basis.asOf(), currency))
            return preview(Status.BASIS_STALE, currency, basis, finalized, null, null);
        return preview(basis.contractRevenue().signum() == 0 ? Status.ZERO_REVENUE : Status.READY, currency, basis, finalized,
                ratio(basis.contractRevenue(), basis.expectedDirectCost()), null);
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID projectId, UUID requestId, CurrentMember member,
                           String estimateInputHash, boolean confirmNetChange) {
        Project project = requireAccess(projectId, member);
        var current = requests.getCurrentReviewItems(requestId);
        if (!projectId.equals(current.projectId())) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "프로젝트의 변경 요청을 찾을 수 없습니다.");
        }
        String currency = project.getProjectCurrency();
        if (!supported(project)) return preview(Status.UNSUPPORTED_CONTRACT, currency, null, List.of(), null, null);

        var finalized = agreements.listFinalizedAmounts(projectId);
        var stored = bases.findFirstByProjectIdOrderByRevisionDesc(projectId).orElse(null);
        if (stored == null) return preview(Status.BASIS_REQUIRED, currency, null, finalized, null, null);
        var basis = toBasis(stored);
        if (!currency.equals(stored.getCurrency()) || !coversFinalized(basis.includedAgreementIds(), finalized, basis.asOf(), currency)) {
            return preview(Status.BASIS_STALE, currency, basis, finalized, null, null);
        }

        BigDecimal before = ratio(basis.contractRevenue(), basis.expectedDirectCost());
        var reviewId = current.reviewVersionId();
        if (reviewId == null) return preview(Status.ESTIMATE_REQUIRED, currency, basis, finalized, before, null);
        if (!requests.isCurrentEstimateReview(requestId, reviewId) || orchestration.hasInvalidatedImpact(requestId)) {
            return preview(Status.ESTIMATE_STALE, currency, basis, finalized, before, null);
        }
        var review = requests.getReviewDetail(projectId, requestId, reviewId);
        if (estimateInputHash == null || estimateInputHash.isBlank()) {
            return preview(Status.ESTIMATE_REQUIRED, currency, basis, finalized, before, null);
        }
        var summary = estimates.getEstimateSummary(reviewId, member.companyMemberId());
        var pricing = summary.pricing();
        if (pricing == null || !pricing.hasNonNull("rate_card_id")
                || !projectId.toString().equals(pricing.path("inputs").path("project_id").asText())
                || !estimateInputHash.equals(pricing.path("input_hash").asText())
                || !currency.equals(summary.currency())
                || !estimates.isCalculationCurrent(reviewId, pricing)) {
            return preview(Status.ESTIMATE_STALE, currency, basis, finalized, before, null);
        }
        if (summary.supplyAmount() == null || !pricing.path("direct_cost").isNumber()) {
            return preview(Status.COST_REQUIRED, currency, basis, finalized, before, null);
        }
        var quoted = new HashSet<UUID>();
        summary.lines().forEach(line -> {
            quoted.add(line.requestItemId());
            if (line.itemIds() != null) quoted.addAll(line.itemIds());
        });
        var reviewItemIds = review.items().stream().map(ProjectMarginGateway.ReviewDetail.Item::requestItemId).toList();
        if (quoted.contains(null) || !reviewItemIds.containsAll(quoted)) {
            return preview(Status.ESTIMATE_STALE, currency, basis, finalized, before, null);
        }
        var quotedStableKeys = review.items().stream().filter(item -> quoted.contains(item.requestItemId()))
                .map(ProjectMarginGateway.ReviewDetail.Item::stableItemKey).filter(Objects::nonNull).toList();
        if (!quotedStableKeys.isEmpty() && agreements.hasFinalizedItems(quotedStableKeys)) {
            return preview(Status.ALREADY_INCLUDED, currency, basis, finalized, before, null);
        }
        var additions = review.items().stream().filter(item -> "feature_add".equals(item.changeKind()))
                .map(ProjectMarginGateway.ReviewDetail.Item::requestItemId).toList();
        if (!confirmNetChange && (quoted.isEmpty() || !additions.containsAll(quoted))) {
            return preview(Status.NET_CHANGE_CONFIRMATION_REQUIRED, currency, basis, finalized, before, null);
        }

        BigDecimal after = ratio(basis.contractRevenue().add(summary.supplyAmount()),
                basis.expectedDirectCost().add(pricing.path("direct_cost").decimalValue()));
        Status status = before == null || after == null ? Status.ZERO_REVENUE
                : pricing.path("provisional").asBoolean(true) ? Status.PROVISIONAL : Status.READY;
        var result = preview(status, currency, basis, finalized, before, after);
        return new Preview(result.status(),result.currency(),result.basis(),result.agreements(),result.beforeRatio(),result.afterRatio(),result.deltaPercentagePoints(),
                ratio(basis.contractRevenue(),basis.expectedDirectCost().add(pricing.path("direct_cost").decimalValue())));
    }

    private Project requireAccess(UUID projectId, CurrentMember member) {
        var project = access.getProject(projectId, member);
        permissions.assertChangeRequestPermission(member.companyMemberId(), projectId, "ANALYZE");
        return project;
    }

    private static boolean supported(Project project) {
        return project.getContractType() == ContractType.FIXED_PRICE && "KRW".equals(project.getProjectCurrency());
    }

    private static boolean coversFinalized(List<UUID> included, List<FinalizedAgreementAmount> finalized,
                                           LocalDate asOf, String currency) {
        var expected = finalized.stream().map(FinalizedAgreementAmount::agreementId).toList();
        return included.size() == expected.size() && new HashSet<>(included).equals(new HashSet<>(expected))
                && finalized.stream().allMatch(agreement -> currency.equals(agreement.currency()) &&
                        !agreement.finalizedAt().atZoneSameInstant(BusinessTime.BUSINESS_ZONE).toLocalDate().isAfter(asOf));
    }

    private static Basis toBasis(ProjectMarginBasis basis) {
        return new Basis(basis.getRevision(), basis.getAsOf(), basis.getContractRevenue(),
                basis.getExpectedDirectCost(), basis.getIncludedAgreementIds());
    }

    private static Preview preview(Status status, String currency, Basis basis, List<FinalizedAgreementAmount> finalized,
                                   BigDecimal before, BigDecimal after) {
        BigDecimal delta = before == null || after == null ? null
                : after.subtract(before).movePointRight(2).setScale(4, RoundingMode.HALF_UP);
        return new Preview(status, currency, basis, finalized, before, after, delta);
    }

    private static BigDecimal ratio(BigDecimal revenue, BigDecimal cost) {
        return revenue.signum() == 0 ? null : revenue.subtract(cost).divide(revenue, 8, RoundingMode.HALF_UP);
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(GlobalErrorCode.CONFLICT, message);
    }
}
