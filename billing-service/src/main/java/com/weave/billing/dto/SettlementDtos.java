package com.weave.billing.dto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
public final class SettlementDtos {
 private SettlementDtos() {}
 public record Row(@NotNull UUID id,@NotBlank @Size(max=100) String installment,@NotBlank @Size(max=300) String name,
   @NotBlank @Size(max=1000) String basis,@NotNull @DecimalMin("0.00") @Digits(integer=16,fraction=2) BigDecimal amount,
   LocalDate billingDate,UUID invoiceId) {}
 public record Save(@NotNull @PositiveOrZero Long expectedRevision,@NotBlank String expectedContextHash,
   @NotEmpty @Size(max=100) List<@Valid Row> rows) {}
 public record Receipt(@NotNull @PositiveOrZero Long expectedRevision,@NotNull UUID invoiceId,
   @NotNull LocalDate receivedAt,@NotBlank @Size(max=2000) String note) {}
 public record ReceiptRecord(UUID invoiceId,LocalDate receivedAt,String note,UUID actor) {}
 public record View(long revision,String contextHash,String currency,BigDecimal targetAmount,BigDecimal plannedAmount,
   BigDecimal difference,boolean contextStale,BigDecimal issuedAmount,BigDecimal awaitingReceipt,BigDecimal plannedBilling,
   List<Row> rows,List<ReceiptRecord> receipts,BigDecimal confirmedChangeAmount) {}
}
