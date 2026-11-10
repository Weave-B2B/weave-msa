package com.weave.billing.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * billing_record — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "billing_record", uniqueConstraints = {@UniqueConstraint(name="uk_billing_record_draft", columnNames="invoice_draft_id"), @UniqueConstraint(name="uk_billing_record_external_number", columnNames="external_invoice_number")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "billing_record_id", nullable = false, updatable = false)
    private UUID billingRecordId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_draft_id", nullable = false)
    private InvoiceDraft invoiceDraft;

    // FK -> project (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "external_invoice_number", nullable = false, length = 100)
    private String externalInvoiceNumber;

    @Column(name = "billed_subtotal", nullable = false, precision = 18, scale = 2)
    private BigDecimal billedSubtotal;

    @Column(name = "billed_tax_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal billedTaxAmount;

    @Column(name = "billed_total_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal billedTotalAmount;

    @Column(name = "issued_date", nullable = false)
    private LocalDate issuedDate;

    @Column(name = "billing_due_date")
    private LocalDate billingDueDate;

    @Column(name = "correction_note", columnDefinition = "text")
    private String correctionNote;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
    public static BillingRecord create(InvoiceDraft draft, UUID projectId, String number,
            BigDecimal subtotal, BigDecimal tax, BigDecimal total, LocalDate issuedDate,
            LocalDate dueDate, String note, UUID actorId, OffsetDateTime now) {
        BillingRecord r = new BillingRecord(); r.invoiceDraft = draft; r.projectId = projectId;
        r.externalInvoiceNumber = number; r.billedSubtotal = subtotal; r.billedTaxAmount = tax;
        r.billedTotalAmount = total; r.issuedDate = issuedDate; r.billingDueDate = dueDate;
        r.correctionNote = note; r.createdBy = actorId; r.createdAt = now; return r;
    }
}
