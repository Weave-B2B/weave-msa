package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentApprovalStatus;

import java.time.LocalDate;

/** A-34 버전 승인 상태 변경 — null인 필드는 바꾸지 않는다 */
public record DocumentVersionUpdateRequest(
        DocumentApprovalStatus documentApprovalStatus,
        LocalDate documentEffectiveDate
) {
}
