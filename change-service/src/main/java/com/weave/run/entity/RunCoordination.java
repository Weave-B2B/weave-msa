package com.weave.run.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * AI Server 총괄 에이전트(Supervisor)의 조율 상태, 실행 임대(Lease), 검토 묶음 영속화 엔티티.
 */
@Entity
@Table(name = "run_coordination")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RunCoordination {

    @Id
    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "coordination_state", nullable = false, columnDefinition = "jsonb")
    private String coordinationState;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "execution_leases", nullable = false, columnDefinition = "jsonb")
    private String executionLeases;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "review_bundle", columnDefinition = "jsonb")
    private String reviewBundle;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static RunCoordination of(UUID runId, String coordinationState, String executionLeases,
                                     String reviewBundle, OffsetDateTime now) {
        RunCoordination entity = new RunCoordination();
        entity.runId = runId;
        entity.coordinationState = coordinationState;
        entity.executionLeases = executionLeases == null ? "{}" : executionLeases;
        entity.reviewBundle = reviewBundle;
        entity.updatedAt = now;
        return entity;
    }

    public void update(String coordinationState, String executionLeases, String reviewBundle, OffsetDateTime now) {
        this.coordinationState = coordinationState;
        this.executionLeases = executionLeases == null ? "{}" : executionLeases;
        this.reviewBundle = reviewBundle;
        this.updatedAt = now;
    }
}
