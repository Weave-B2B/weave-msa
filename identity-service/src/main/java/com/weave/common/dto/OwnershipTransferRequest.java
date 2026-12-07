package com.weave.common.dto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
public record OwnershipTransferRequest(@NotNull UUID targetCompanyMemberId, @NotNull @Valid AccountDepartureRequest proof) {
    @Override public String toString() { return "OwnershipTransferRequest[REDACTED]"; }
}
