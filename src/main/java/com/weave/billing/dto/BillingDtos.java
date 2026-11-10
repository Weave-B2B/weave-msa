package com.weave.billing.dto;

import com.weave.billing.domain.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class BillingDtos {
 private BillingDtos() {}
 public record EligibilityView(UUID agreementItemId, boolean executable, List<String> blockers) {}
 public record BillingEligibilityView(UUID agreementItemId, boolean eligible, List<String> blockers,
   BigDecimal agreedAmount, BigDecimal issuedAmount, BigDecimal remainingAmount) {}
 public record ExecutionCreate(@NotNull UUID agreementItemId) {}
 public record StatusChange(@NotNull ExecutionStatus status, @NotBlank String reason, LocalDate completedDate) {}
 public record EffortInput(UUID actualEffortId, @NotNull UUID jobRoleId,
   @NotNull @DecimalMin("0.01") BigDecimal actualMd, @DecimalMin("0.00") BigDecimal actualInternalRate, String note) {}
 public record ExecutionResult(@NotEmpty List<@Valid EffortInput> efforts,
   @DecimalMin("0.00") BigDecimal actualScheduleImpact, LocalDate completedDate) {}
 public record EffortView(UUID id, UUID jobRoleId, BigDecimal actualMd, BigDecimal rate, String note) {}
 public record ExecutionView(UUID id, UUID agreementItemId, ExecutionStatus status, OffsetDateTime authorizedAt,
   LocalDate completedDate, BigDecimal scheduleImpact, List<EffortView> efforts) {}
 public record AcceptanceCreate(@NotNull AcceptanceStatus status, String note,
   OffsetDateTime confirmedAt, List<UUID> evidenceFileIds) {}
 public record AcceptanceView(UUID id, UUID executionId, AcceptanceStatus status, String note,
   OffsetDateTime confirmedAt, List<UUID> evidenceFileIds) {}
 public record ConditionView(UUID id, String text, BillingConditionStatus status, UUID fileObjectId, OffsetDateTime checkedAt) {}
 public record ConditionCreate(@NotBlank @Size(max=2000) String text, UUID evidenceFileId) {}
 public record ConditionStatusChange(@NotNull BillingConditionStatus status, @NotBlank @Size(max=1000) String reason) {}
 public record AcceptanceAndConditionsView(AcceptanceView acceptance, List<ConditionView> conditions) {}
 public record CandidateCreate(@NotNull UUID agreementItemId,
   @NotNull @DecimalMin("0.01") @DecimalMax("100.00") BigDecimal billingRatio) {}
 public record CandidateView(UUID id, UUID projectId, UUID agreementItemId, BigDecimal ratio,
   BillingEligibilityStatus status, BigDecimal agreedAmount, BigDecimal issuedAmount, BigDecimal remainingAmount) {}
 public record InvoiceLineInput(@NotNull UUID billingCandidateId,
   @NotNull @DecimalMin("0.01") BigDecimal amount) {}
 public record InvoiceCreate(@NotNull UUID projectId, String description, @NotEmpty List<@Valid InvoiceLineInput> items,
   @NotNull @DecimalMin("0.00") BigDecimal taxAmount, LocalDate billingDate, LocalDate dueDate) {}
 public record InvoiceUpdate(String description, @NotEmpty List<@Valid InvoiceLineInput> items,
   @NotNull @DecimalMin("0.00") BigDecimal taxAmount, LocalDate billingDate, LocalDate dueDate) {}
 public record InvoiceLineView(UUID invoiceItemId, UUID candidateId, BigDecimal amount) {}
 public record InvoiceView(UUID id, UUID projectId, InvoiceStatus status, String description,
   BigDecimal subtotal, BigDecimal tax, BigDecimal total, LocalDate billingDate, LocalDate dueDate,
   List<InvoiceLineView> items) {}
 public record IssueInvoice(@NotBlank String externalInvoiceNumber, @NotNull LocalDate issuedDate,
   LocalDate dueDate, String correctionNote, List<UUID> evidenceFileIds) {}
 public record BillingRecordView(UUID id, UUID draftId, String externalNumber, BigDecimal subtotal,
   BigDecimal tax, BigDecimal total, LocalDate issuedDate) {}
 public record AmountValidation(UUID agreementItemId, BigDecimal agreedAmount,
   BigDecimal issuedAmount, BigDecimal remainingAmount, boolean exceeded) {}
}
