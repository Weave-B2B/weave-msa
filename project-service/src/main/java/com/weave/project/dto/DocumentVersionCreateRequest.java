package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentApprovalStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.UUID;

/** A-13 새 버전 등록 — 같은 이름 문서가 있을 때 ("동일한 이름이 있어요"). 승인 상태를 비우면 DRAFT */
public record DocumentVersionCreateRequest(
        @NotNull UUID fileObjectId,
        DocumentApprovalStatus documentApprovalStatus,
        LocalDate documentEffectiveDate,
        @jakarta.validation.constraints.Size(max = 1000) String versionNote,
        @Valid BaselineApplyRequest baselineApply
) {
}
