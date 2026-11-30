package com.weave.project.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** PM-confirmed effective contract revenue and estimated direct cost at completion. */
@Entity
@Table(name = "project_margin_basis")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectMarginBasis {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long revision;
    private UUID projectId;
    private String currency;
    private LocalDate asOf;
    private BigDecimal contractRevenue;
    private BigDecimal expectedDirectCost;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<UUID> includedAgreementIds;

    private UUID createdBy;
    private OffsetDateTime createdAt;

    public static ProjectMarginBasis create(UUID projectId, String currency, LocalDate asOf,
            BigDecimal revenue, BigDecimal cost, List<UUID> agreements, UUID actor, OffsetDateTime now) {
        var basis = new ProjectMarginBasis();
        basis.projectId = projectId;
        basis.currency = currency;
        basis.asOf = asOf;
        basis.contractRevenue = revenue;
        basis.expectedDirectCost = cost;
        basis.includedAgreementIds = List.copyOf(agreements);
        basis.createdBy = actor;
        basis.createdAt = now;
        return basis;
    }
}
