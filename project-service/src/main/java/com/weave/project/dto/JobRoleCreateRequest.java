package com.weave.project.dto;

import com.weave.project.entity.enums.JobRoleCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A-29 직무 등록 */
public record JobRoleCreateRequest(
        @NotNull JobRoleCode jobRoleCode,
        @NotBlank @Size(max = 100) String jobRoleName
) {
}
