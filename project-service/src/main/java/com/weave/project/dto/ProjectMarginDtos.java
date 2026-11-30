package com.weave.project.dto;

import com.weave.project.integration.ProjectMarginGateway.FinalizedAgreementAmount;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ProjectMarginDtos {
    private ProjectMarginDtos() {}

    public record SaveBasis(
            @NotNull @PositiveOrZero Long expectedRevision,
            @NotNull LocalDate asOf,
            @NotNull @PositiveOrZero @Digits(integer = 16, fraction = 2) BigDecimal contractRevenue,
            @NotNull @PositiveOrZero @Digits(integer = 16, fraction = 2) BigDecimal expectedDirectCost,
            @NotNull List<@NotNull UUID> includedAgreementIds
    ) {}

    public record Basis(long revision, LocalDate asOf, BigDecimal contractRevenue,
                        BigDecimal expectedDirectCost, List<UUID> includedAgreementIds) {}

    public enum Status {
        READY, PROVISIONAL, UNSUPPORTED_CONTRACT, BASIS_REQUIRED, BASIS_STALE,
        ESTIMATE_REQUIRED, ESTIMATE_STALE, COST_REQUIRED, NET_CHANGE_CONFIRMATION_REQUIRED,
        ALREADY_INCLUDED, ZERO_REVENUE
    }

    /** Ratios use fractional values. Delta is in percentage points. */
    public record Preview(Status status, String currency, Basis basis,
            List<FinalizedAgreementAmount> agreements, BigDecimal beforeRatio,
            BigDecimal afterRatio, BigDecimal deltaPercentagePoints, BigDecimal noChargeRatio) {
        public Preview(Status status,String currency,Basis basis,List<FinalizedAgreementAmount> agreements,BigDecimal before,BigDecimal after,BigDecimal delta) {
            this(status,currency,basis,agreements,before,after,delta,null);
        }
    }
}
