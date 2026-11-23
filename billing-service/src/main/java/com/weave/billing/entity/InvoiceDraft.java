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
 * invoice_draft — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "invoice_draft")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InvoiceDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "invoice_draft_id", nullable = false, updatable = false)
    private UUID invoiceDraftId;

    // FK -> project (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "draft_subtotal", nullable = false, precision = 18, scale = 2)
    private BigDecimal draftSubtotal;

    @Column(name = "draft_tax_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal draftTaxAmount;

    @Column(name = "draft_total_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal draftTotalAmount;

    @Column(name = "billing_date")
    private LocalDate billingDate;

    @Column(name = "draft_due_date")
    private LocalDate draftDueDate;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
    public static InvoiceDraft create(UUID projectId, String description, BigDecimal subtotal,
            BigDecimal tax, BigDecimal total, LocalDate billingDate, LocalDate dueDate,
            UUID actorId, OffsetDateTime now) {
        InvoiceDraft d = new InvoiceDraft(); d.projectId = projectId; d.description = description;
        d.draftSubtotal = subtotal; d.draftTaxAmount = tax; d.draftTotalAmount = total;
        d.billingDate = billingDate; d.draftDueDate = dueDate; d.createdBy = actorId; d.createdAt = now; return d;
    }
    public void update(String description, BigDecimal subtotal, BigDecimal tax, BigDecimal total,
            LocalDate billingDate, LocalDate dueDate) {
        this.description = description; draftSubtotal = subtotal; draftTaxAmount = tax;
        draftTotalAmount = total; this.billingDate = billingDate; draftDueDate = dueDate;
    }
}
