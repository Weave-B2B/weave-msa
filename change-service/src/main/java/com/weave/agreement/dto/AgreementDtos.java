package com.weave.agreement.dto;

import com.weave.agreement.domain.ChargeType;
import com.weave.agreement.domain.CommercialDecision;
import com.weave.agreement.domain.CustomerResponseStatus;
import com.weave.agreement.domain.DeliveryChannel;
import com.weave.agreement.domain.ProposalStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class AgreementDtos {
    private AgreementDtos() {}

    public record AiDraftRequest(@NotNull UUID reviewVersionId,
            @Pattern(regexp = "[0-9a-fA-F]{64}") String inputHash) {}

    public record AiDraftResponse(UUID aiAnalysisId, String status) {}

    public record RegistrationDetails(@Size(max=300) String title, @Size(max=500) String recipient,
            java.time.LocalDate validUntil, @Size(max=1000) String deliveryImpact) {}

    public record ProposalCreateRequest(@NotNull UUID reviewVersionId,
            @NotBlank String proposalText,
            @NotNull @DecimalMin("0.00") BigDecimal proposedAmount,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
            @Pattern(regexp="[a-f0-9]{64}") String calculationSnapshotHash, @Valid RegistrationDetails registrationDetails) {
        public ProposalCreateRequest(UUID review,String text,BigDecimal amount,String currency,String hash) { this(review,text,amount,currency,hash,null); }
        public ProposalCreateRequest(UUID reviewVersionId,String proposalText,BigDecimal proposedAmount,String currency) {
            this(reviewVersionId,proposalText,proposedAmount,currency,null,null);
        }
    }

    public record ProposalUpdateRequest(@NotBlank String proposalText,
            @NotNull @DecimalMin("0.00") BigDecimal proposedAmount,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency, @Valid RegistrationDetails registrationDetails,
            @Pattern(regexp="[a-f0-9]{64}") String calculationSnapshotHash,
            @Pattern(regexp="[a-f0-9]{64}") String expectedContentHash) {
        public ProposalUpdateRequest(String text,BigDecimal amount,String currency) { this(text,amount,currency,null,null,null); }
    }

    public record ProposalResponse(UUID proposalVersionId, UUID reviewVersionId, int versionNo,
            String proposalText, BigDecimal proposedAmount, String currency, String contentHash,
            ProposalStatus status, OffsetDateTime frozenAt, OffsetDateTime createdAt, UUID createdBy,
            String calculationSnapshotHash, RegistrationDetails registrationDetails) {
        public ProposalResponse(UUID id,UUID review,int version,String text,BigDecimal amount,String currency,String hash,
                ProposalStatus status,OffsetDateTime frozenAt,OffsetDateTime createdAt,UUID createdBy,String calc) {
            this(id,review,version,text,amount,currency,hash,status,frozenAt,createdAt,createdBy,calc,null);
        }
        public ProposalResponse(UUID id,UUID review,int version,String text,BigDecimal amount,String currency,String hash,
                ProposalStatus status,OffsetDateTime frozenAt,OffsetDateTime createdAt,UUID createdBy) {
            this(id,review,version,text,amount,currency,hash,status,frozenAt,createdAt,createdBy,null);
        }
    }

    public record DeliveryCreateRequest(@NotNull UUID internalApprovalId,
            @NotBlank @Size(max = 500) String recipient,
            @NotNull DeliveryChannel channel,
            @NotNull OffsetDateTime sentAt,
            String note) {}

    public record DeliveryResponse(UUID deliveryRecordId, UUID proposalVersionId,
            UUID internalApprovalId, String recipient, DeliveryChannel channel,
            OffsetDateTime sentAt, String note, UUID createdBy) {}

    public record AgreementItemInput(@NotNull UUID requestItemId, String agreedScope,
            @NotNull @DecimalMin("0.00") BigDecimal agreedAmount,
            @NotNull ChargeType chargeType) {}

    public record FinalAgreementInput(@NotNull UUID projectId, UUID documentVersionId,
            UUID baselineId, @NotNull CommercialDecision commercialDecision,
            @NotNull @DecimalMin("0.00") BigDecimal agreedAmount,
            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
            @NotNull Boolean completionRequired, @NotNull Boolean acceptanceRequired,
            @NotEmpty List<@Valid AgreementItemInput> items) {}

    public record CustomerResponseCreateRequest(@NotNull CustomerResponseStatus status,
            String originalText, @NotBlank @Size(max = 100) String responderName,
            @Size(max = 100) String responderPosition,
            @NotNull OffsetDateTime confirmedAt,
            List<UUID> evidenceFileIds,
            @Valid FinalAgreementInput finalAgreement) {}

    public record AgreementItemResponse(UUID agreementItemId, UUID requestItemId,
            String agreedScope, BigDecimal agreedAmount, ChargeType chargeType) {}

    public record FinalAgreementResponse(UUID changeAgreementId, UUID projectId,
            CommercialDecision commercialDecision, BigDecimal agreedAmount, String currency,
            boolean completionRequired, boolean acceptanceRequired, OffsetDateTime finalizedAt,
            List<AgreementItemResponse> items) {}

    public record CustomerResponseView(UUID customerResponseId, UUID deliveryRecordId,
            CustomerResponseStatus status, String originalText, String responderName,
            String responderPosition, OffsetDateTime confirmedAt, List<UUID> evidenceFileIds,
            FinalAgreementResponse finalAgreement) {}

    public record HistoryEvent(String type, OffsetDateTime occurredAt, UUID referenceId,
            String status, String summary) {}
}
