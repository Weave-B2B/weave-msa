package com.weave.agreement.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import com.weave.agreement.domain.CustomerResponseStatus;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * customer_response — E파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "customer_response")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CustomerResponse {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "customer_response_id", nullable = false, updatable = false)
    private UUID customerResponseId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "delivery_record_id", nullable = false)
    private DeliveryRecord deliveryRecord;

    @Column(name = "response_status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    private CustomerResponseStatus responseStatus;

    @Column(name = "response_original_text", columnDefinition = "text")
    private String responseOriginalText;

    @Column(name = "responder_name", nullable = false, length = 100)
    private String responderName;

    @Column(name = "responder_position", length = 100)
    private String responderPosition;

    @Column(name = "response_confirmed_at", nullable = false)
    private OffsetDateTime responseConfirmedAt;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    public static CustomerResponse create(DeliveryRecord delivery, CustomerResponseStatus status,
            String originalText, String responderName, String responderPosition,
            OffsetDateTime confirmedAt, UUID createdBy, OffsetDateTime now) {
        CustomerResponse response = new CustomerResponse();
        response.deliveryRecord = delivery;
        response.responseStatus = status;
        response.responseOriginalText = originalText;
        response.responderName = responderName;
        response.responderPosition = responderPosition;
        response.responseConfirmedAt = confirmedAt;
        response.createdBy = createdBy;
        response.createdAt = now;
        return response;
    }
}
