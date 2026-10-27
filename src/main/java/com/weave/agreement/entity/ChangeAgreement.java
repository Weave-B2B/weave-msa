package com.weave.agreement.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * change_agreement — E파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "change_agreement")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeAgreement {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "change_agreement_id", nullable = false, updatable = false)
    private UUID changeAgreementId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_response_id", nullable = false)
    private CustomerResponse customerResponse;

    // FK -> project (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    // FK -> document_version (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "document_version_id")
    private UUID documentVersionId;

    // FK -> baseline (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "baseline_id")
    private UUID baselineId;

    @Column(name = "agreement_commercial_decision", nullable = false, length = 30)
    private String agreementCommercialDecision;

    @Column(name = "agreed_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal agreedAmount;

    @Column(name = "agreement_currency", nullable = false, length = 3)
    private String agreementCurrency;

    @Column(name = "completion_required", nullable = false)
    private Boolean completionRequired;

    @Column(name = "acceptance_required", nullable = false)
    private Boolean acceptanceRequired;

    @Column(name = "finalized_at", nullable = false)
    private OffsetDateTime finalizedAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
