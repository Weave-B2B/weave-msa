package com.weave.agreement.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import com.weave.agreement.domain.DeliveryChannel;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * delivery_record — E파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "delivery_record")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeliveryRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "delivery_record_id", nullable = false, updatable = false)
    private UUID deliveryRecordId;

    // FK -> internal_approval (D파트 estimate) : 다른 파트는 ID로만 참조
    @Column(name = "internal_approval_id", nullable = false)
    private UUID internalApprovalId;

    @Column(name = "delivery_recipient", nullable = false, length = 500)
    private String deliveryRecipient;

    @Column(name = "delivery_channel", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    private DeliveryChannel deliveryChannel;

    @Column(name = "sent_at", nullable = false)
    private OffsetDateTime sentAt;

    @Column(name = "delivery_note", columnDefinition = "text")
    private String deliveryNote;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static DeliveryRecord create(UUID internalApprovalId, String recipient,
            DeliveryChannel channel, OffsetDateTime sentAt, String note, UUID createdBy) {
        DeliveryRecord record = new DeliveryRecord();
        record.internalApprovalId = internalApprovalId;
        record.deliveryRecipient = recipient;
        record.deliveryChannel = channel;
        record.sentAt = sentAt;
        record.deliveryNote = note;
        record.createdBy = createdBy;
        return record;
    }
}
