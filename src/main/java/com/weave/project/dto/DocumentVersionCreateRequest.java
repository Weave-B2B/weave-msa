package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentApprovalStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.UUID;

/** A-13 새 버전 등록 */
public record DocumentVersionCreateRequest(
        @NotNull UUID fileObjectId,
        @NotNull DocumentApprovalStatus documentApprovalStatus,
        LocalDate documentEffectiveDate,
        @Valid BaselineChangeRequest baselineChange
) {
}
