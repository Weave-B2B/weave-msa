package com.weave.common.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CompanyMemberCreateRequest(
        @NotBlank @Size(max = 100) String memberName,
        @NotBlank @Email @Size(max = 320) String memberEmail,
        @NotBlank @Size(max = 30) String memberRole,
        Boolean canApprove
) { }
