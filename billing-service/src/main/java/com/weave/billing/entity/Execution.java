package com.weave.billing.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.weave.billing.domain.ExecutionStatus;

/**
 * execution — F파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "execution", uniqueConstraints = @UniqueConstraint(name="uk_execution_agreement_item", columnNames="agreement_item_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Execution {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "execution_id", nullable = false, updatable = false)
    private UUID executionId;

    @Column(name = "execution_status", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    private ExecutionStatus executionStatus;

    // FK -> company_member (G파트 common) : 다른 파트는 ID로만 참조
    @Column(name = "company_member_id", nullable = false)
    private UUID companyMemberId;

    @Column(name = "authorized_at", nullable = false)
    private OffsetDateTime authorizedAt;

    @Column(name = "completed_date")
    private LocalDate completedDate;

    @Column(name = "actual_schedule_impact", precision = 10, scale = 2)
    private BigDecimal actualScheduleImpact;

    // FK -> agreement_item (E파트 agreement) : 다른 파트는 ID로만 참조
    @Column(name = "agreement_item_id", nullable = false)
    private UUID agreementItemId;

    public static Execution create(UUID agreementItemId, UUID actorId, OffsetDateTime now) {
        Execution e = new Execution();
        e.agreementItemId = agreementItemId; e.companyMemberId = actorId;
        e.authorizedAt = now; e.executionStatus = ExecutionStatus.NOT_STARTED;
        return e;
    }
    public void changeStatus(ExecutionStatus status, LocalDate completedDate) {
        this.executionStatus = status;
        if (status == ExecutionStatus.COMPLETED) this.completedDate = completedDate;
    }
    public void updateResult(BigDecimal scheduleImpact, LocalDate completedDate) {
        this.actualScheduleImpact = scheduleImpact; this.completedDate = completedDate;
    }
}
