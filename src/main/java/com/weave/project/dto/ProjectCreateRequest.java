package com.weave.project.dto;

import com.weave.project.entity.enums.ContractType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/** A-04 프로젝트 등록 */
public record ProjectCreateRequest(
        @NotBlank @Size(max = 255) String customerName,
        @NotBlank @Size(max = 255) String projectName,
        @NotNull ContractType contractType,
        LocalDate startDate,
        LocalDate endDate,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "대문자 3자리여야 합니다.") String projectCurrency,
        /** 비우면 등록한 본인이 PM. G(project_member) 연결 전에는 저장하지 않는다 */
        UUID pmCompanyMemberId
) {
}
