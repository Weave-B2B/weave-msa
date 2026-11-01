package com.weave.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A-18 기준선 변경 — documentVersionIds는 새 기준선에 넣을 버전 "전체" */
public record BaselineCreateRequest(
        @NotEmpty List<@NotNull UUID> documentVersionIds,
        @NotNull LocalDate baselineEffectiveDate,
        @NotBlank String changeReason,
        /** E-10에서 호출할 때만 씀. baseline 테이블에 컬럼이 없어 아직 저장하지 않는다 */
        UUID changeAgreementId
) {
}
