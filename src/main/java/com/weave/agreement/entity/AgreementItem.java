package com.weave.agreement.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * agreement_item — E파트 소유 (ERD v0.6)
 * ERD v0.6 신규 — 최종 합의 항목. E(agreement) 소유로 가정.
 */
@Entity
@Table(name = "agreement_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AgreementItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "agreement_item_id", nullable = false, updatable = false)
    private UUID agreementItemId;

    @Column(name = "agreed_scope", columnDefinition = "text")
    private String agreedScope;

    @Column(name = "agreed_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal agreedAmount;

    @Column(name = "charge_type", nullable = false, length = 30)
    private String chargeType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "change_agreement_id", nullable = false)
    private ChangeAgreement changeAgreement;

    // FK -> request_item (B파트 changerequest) : 다른 파트는 ID로만 참조
    @Column(name = "request_item_id", nullable = false)
    private UUID requestItemId;
}
