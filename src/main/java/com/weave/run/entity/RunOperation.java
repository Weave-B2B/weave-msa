package com.weave.run.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 처리한 operation_id의 최초 receipt. 같은 요청의 재전송(재시도)이 중복 반영되지 않게 한다. Run 단위로 유일하다. */
@Entity
@Table(name = "run_operation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RunOperation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "run_operation_id", nullable = false, updatable = false)
    private UUID runOperationId;

    @Column(name = "run_id", nullable = false, updatable = false)
    private UUID runId;

    @Column(name = "operation_id", nullable = false, updatable = false, length = 255)
    private String operationId;

    @Column(name = "request_type", nullable = false, updatable = false, length = 30)
    private String requestType;

    @Column(name = "request_digest", nullable = false, updatable = false, length = 64, columnDefinition = "char(64)")
    private String requestDigest;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "receipt", nullable = false, updatable = false, columnDefinition = "jsonb")
    private String receipt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    public static RunOperation of(UUID runId, String operationId, String requestType, String requestDigest,
                                  String receipt, OffsetDateTime now) {
        RunOperation operation = new RunOperation();
        operation.runId = runId;
        operation.operationId = operationId;
        operation.requestType = requestType;
        operation.requestDigest = requestDigest;
        operation.receipt = receipt;
        operation.createdAt = now;
        return operation;
    }
}
