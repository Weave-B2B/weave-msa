package com.weave.billing.entity;
import com.weave.billing.dto.SettlementDtos.*;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
@Entity @Table(name="project_settlement_plan") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class SettlementPlan {
 @Id private UUID projectId;
 private long revision;
 private String contextHash;
 @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition="jsonb") private List<Row> rows;
 @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition="jsonb") private List<ReceiptRecord> receipts;
 private UUID updatedBy;
 private OffsetDateTime updatedAt;
 public static SettlementPlan create(UUID projectId) { var p=new SettlementPlan();p.projectId=projectId;p.revision=0;p.rows=List.of();p.receipts=List.of();return p; }
 public static SettlementPlan create(UUID projectId, String contextHash) { var p=create(projectId);p.contextHash=contextHash;return p; }
 public void save(String hash,List<Row> rows,UUID actor,OffsetDateTime now) { contextHash=hash;this.rows=List.copyOf(rows);touch(actor,now); }
 public void receive(ReceiptRecord receipt,UUID actor,OffsetDateTime now) { var all=new ArrayList<>(receipts);all.add(receipt);receipts=List.copyOf(all);touch(actor,now); }
 private void touch(UUID actor,OffsetDateTime now){revision++;updatedBy=actor;updatedAt=now;}
}
