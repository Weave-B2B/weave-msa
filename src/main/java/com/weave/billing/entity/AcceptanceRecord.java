package com.weave.billing.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * acceptance_record — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "acceptance_record")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AcceptanceRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "acceptance_record_id", nullable = false, updatable = false)
    private UUID acceptanceRecordId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "execution_id", nullable = false)
    private Execution execution;

    @Column(name = "acceptance_status", nullable = false, length = 30)
    private String acceptanceStatus;

    @Column(name = "acceptance_note", columnDefinition = "text")
    private String acceptanceNote;

    @Column(name = "acceptance_confirmed_at")
    private OffsetDateTime acceptanceConfirmedAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;
}
