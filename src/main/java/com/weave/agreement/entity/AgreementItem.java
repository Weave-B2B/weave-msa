package com.weave.agreement.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
import com.weave.agreement.domain.ChargeType;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * agreement_item — E파트 소유 (ERD v0.6)
 * ERD v0.6 신규 — 최종 합의 항목. E(agreement) 소유로 가정.
 */
@Entity
@Table(name = "agreement_item", uniqueConstraints = @UniqueConstraint(
        name = "uk_agreement_item_request", columnNames = {"change_agreement_id", "request_item_id"}))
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
    @Enumerated(EnumType.STRING)
    private ChargeType chargeType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "change_agreement_id", nullable = false)
    private ChangeAgreement changeAgreement;

    // FK -> request_item (B파트 changerequest) : 다른 파트는 ID로만 참조
    @Column(name = "request_item_id", nullable = false)
    private UUID requestItemId;

    public static AgreementItem create(ChangeAgreement agreement, UUID requestItemId,
            String scope, BigDecimal amount, ChargeType chargeType) {
        AgreementItem item = new AgreementItem();
        item.changeAgreement = agreement;
        item.requestItemId = requestItemId;
        item.agreedScope = scope;
        item.agreedAmount = amount;
        item.chargeType = chargeType;
        return item;
    }
}
