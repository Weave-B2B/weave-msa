package com.weave.project.dto;

import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A-12 문서 등록 (첫 버전) — 화면 "문서추가". 문서 코드는 서버가 발급한다.
 *
 * @param documentApprovalStatus 비우면 DRAFT (화면 "검토 중")
 * @param documentEffectiveDate  화면 "기준 적용일"
 * @param baselineApply          함께 기준선에 넣을 때 (선택)
 */
public record DocumentCreateRequest(
        @NotBlank @Size(max = 500) String documentTitle,
        @NotNull DocumentType documentType,
        @NotNull UUID fileObjectId,
        DocumentApprovalStatus documentApprovalStatus,
        LocalDate documentEffectiveDate,
        @Valid BaselineApplyRequest baselineApply
) {
}
