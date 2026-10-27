package com.weave.billing.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * invoice_item — F파트 소유 (ERD v0.6)
 * ERD v0.6 신규 — 청구서 1개에 여러 청구 항목.
 */
@Entity
@Table(name = "invoice_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InvoiceItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "invoice_item_id", nullable = false, updatable = false)
    private UUID invoiceItemId;

    @Column(name = "billed_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal billedAmount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_draft_id", nullable = false)
    private InvoiceDraft invoiceDraft;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "billing_candidate_id", nullable = false)
    private BillingCandidate billingCandidate;
}
