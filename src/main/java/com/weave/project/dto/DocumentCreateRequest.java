package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/** A-12 문서 등록 (첫 버전) */
public record DocumentCreateRequest(
        @NotBlank @Size(max = 500) String documentTitle,
        @NotNull DocumentType documentType,
        @NotNull UUID fileObjectId,
        @NotNull DocumentApprovalStatus documentApprovalStatus,
        LocalDate documentEffectiveDate,
        @Valid BaselineChangeRequest baselineChange
) {
}
