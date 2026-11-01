package com.weave.project.dto;

import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.ProjectStatus;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** A-07 프로젝트 수정 — 보내지 않았거나 null인 필드는 바꾸지 않는다 */
public record ProjectUpdateRequest(
        @Size(min = 1, max = 255) @Pattern(regexp = ".*\\S.*", message = "공백일 수 없습니다.") String customerName,
        @Size(min = 1, max = 255) @Pattern(regexp = ".*\\S.*", message = "공백일 수 없습니다.") String projectName,
        ContractType contractType,
        LocalDate startDate,
        LocalDate endDate,
        @Pattern(regexp = "^[A-Z]{3}$", message = "대문자 3자리여야 합니다.") String projectCurrency,
        ProjectStatus projectStatus
) {
}
