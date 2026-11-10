package com.weave.billing.entity;
import com.weave.billing.domain.ExecutionStatus;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.*;
@Entity @Table(name="execution_status_history") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class ExecutionStatusHistory {
 @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID executionStatusHistoryId;
 @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="execution_id") private Execution execution;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=30) private ExecutionStatus fromStatus;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=30) private ExecutionStatus toStatus;
 @Column(nullable=false,columnDefinition="text") private String reason;
 @Column(nullable=false) private UUID changedBy;
 @Column(nullable=false) private OffsetDateTime changedAt;
 public static ExecutionStatusHistory create(Execution e, ExecutionStatus from, ExecutionStatus to,
   String reason, UUID actor, OffsetDateTime at) { var h=new ExecutionStatusHistory(); h.execution=e;
   h.fromStatus=from; h.toStatus=to; h.reason=reason; h.changedBy=actor; h.changedAt=at; return h; }
}
