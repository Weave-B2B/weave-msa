package com.weave.common.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** G-09: 이미 회사에 등록된 구성원을 프로젝트에 배정한다. */
public record ProjectMemberCreateRequest(
        @NotNull UUID companyMemberId,
        @NotBlank @Size(max = 30) String projectRole
) { }
