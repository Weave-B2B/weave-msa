package com.weave.agreement.service;

import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.change.integration.ChangeProjectGateway;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProposalPdfService {
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final AgreementService agreements;
    private final ChangeRequestFacade requests;
    private final EstimateFacade estimates;
    private final ChangeProjectGateway projects;
    private final ProposalPdfRenderer renderer;

    public enum DocumentKind { QUOTATION, AGREEMENT_DRAFT }
    public record Pdf(String fileName, byte[] bytes) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Pdf generate(CurrentMember member, UUID proposalId, DocumentKind kind, String expectedContentHash,
            UUID approvalId, boolean download) {
        UUID actor = member.companyMemberId();
        var proposal = agreements.getProposal(proposalId, actor);
        var review = requests.getReviewContext(proposal.reviewVersionId());
        if (!Objects.equals(proposal.contentHash(), expectedContentHash) || !review.latestFrozenVersion()) {
            throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE);
        }
        var estimate = estimates.getEstimateSummary(proposal.reviewVersionId(), actor);
        if (estimate.pricing() == null || proposal.calculationSnapshotHash() == null
                || !proposal.calculationSnapshotHash().equals(estimate.pricing().path("input_hash").asText())
                || estimate.supplyAmount() == null || estimate.vat() == null || estimate.grandTotal() == null
                || !Objects.equals(proposal.currency(), estimate.currency())
                || proposal.proposedAmount().compareTo(estimate.supplyAmount()) != 0
                || !estimates.isCalculationCurrent(proposal.reviewVersionId(), estimate.pricing())) {
            throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE);
        }
        var details = proposal.registrationDetails();
        boolean internallyApproved = approvalId != null;
        if (download && !internallyApproved) throw new BusinessException(AgreementErrorCode.APPROVAL_REQUIRED);
        if (internallyApproved) {
            var approval = estimates.getInternalApproval(proposalId, actor);
            if (!"APPROVED".equals(approval.internalApprovalStatus())
                    || !approvalId.equals(approval.internalApprovalId())
                    || !expectedContentHash.equals(approval.approvedContentHash())) {
                throw new BusinessException(AgreementErrorCode.APPROVAL_REQUIRED);
            }
            if (details == null || details.recipient() == null || details.recipient().isBlank() || details.validUntil() == null) {
                throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_INCOMPLETE);
            }
        }

        var request = requests.getDetailForMember(review.projectId(), review.changeRequestId(), actor);
        var project = projects.getProjectLabels(java.util.List.of(review.projectId())).get(review.projectId());
        String requestNumber = present(request.crNumber(), review.changeRequestId().toString());
        String suffix = requestNumber + "-r" + review.reviewVersionNo() + "-v" + proposal.versionNo();
        boolean agreement = kind == DocumentKind.AGREEMENT_DRAFT;
        String documentNumber = (agreement ? "CO-DRAFT-" : "QUO-") + suffix;
        String heading = agreement ? "변경협의서 초안"
                : present(details == null ? null : details.title(), "변경 견적서");
        var billable = estimate.lines().stream().filter(line -> !Boolean.FALSE.equals(line.billable())).toList();
        var lines = billable.stream().map(line -> new ProposalPdfRenderer.Line(line.task(), line.jobRoleCode(),
                        decimal(line.estimatedMd()), money(line.sellingRateSnapshot(), estimate.currency()),
                        money(line.sellingAmount(), estimate.currency())))
                .toList();
        if (lines.isEmpty()) throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_INCOMPLETE);
        BigDecimal hoursPerMd = estimate.pricing().path("hours_per_md").isNumber()
                ? estimate.pricing().get("hours_per_md").decimalValue()
                : estimate.pricing().path("hours_per_md").asText().matches("[0-9]+(\\.[0-9]+)?")
                    ? new BigDecimal(estimate.pricing().get("hours_per_md").asText()) : null;
        String contract = review.baselineId() == null ? ""
                : projects.getBaselineContractReferences(review.projectId(), review.baselineId());
        var data = new ProposalPdfRenderer.Document(
                agreement, internallyApproved, heading, documentNumber, requestNumber,
                project.projectName(), present(project.customerName(), "확인 필요"),
                present(details == null ? null : details.recipient(), "확인 필요"),
                proposal.createdAt().atZoneSameInstant(KST).toLocalDate().toString(),
                details == null || details.validUntil() == null ? "확인 필요" : details.validUntil().toString(),
                present(contract, "확인 필요"),
                present(details == null ? null : details.deliveryImpact(), "확인 필요"),
                present(estimate.estimatedCompletionDate(), "확인 필요"),
                hoursPerMd == null ? "확인 필요" : decimal(hoursPerMd) + "시간",
                decimal(billable.stream().map(line -> line.estimatedMd()).reduce(BigDecimal.ZERO, BigDecimal::add)),
                money(estimate.subtotal(), estimate.currency()), adjustment(estimate.discount(), estimate.currency(), true),
                adjustment(estimate.contingency(), estimate.currency(), false),
                adjustment(estimate.pricing().path("surcharge_amount").isNumber()
                        ? estimate.pricing().get("surcharge_amount").decimalValue() : null, estimate.currency(), false),
                money(estimate.supplyAmount(), estimate.currency()), money(estimate.vat(), estimate.currency()),
                money(estimate.grandTotal(), estimate.currency()), lines);
        return new Pdf(documentNumber + ".pdf", renderer.render(data));
    }

    private static String present(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String decimal(BigDecimal value) {
        return value == null ? "—" : value.stripTrailingZeros().toPlainString();
    }

    private static String adjustment(BigDecimal value, String currency, boolean discount) {
        return value == null || value.signum() == 0 ? null : money(discount ? value.negate() : value, currency);
    }

    private static String money(BigDecimal value, String currency) {
        if (value == null) return "—";
        var number = NumberFormat.getNumberInstance(Locale.KOREA);
        number.setMaximumFractionDigits(2);
        return number.format(value) + ("KRW".equals(currency) ? "원" : " " + currency);
    }
}

