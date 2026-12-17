package com.weave.common.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** 노출 권한 하나의 역할별 설정. 회사 관리자(OWNER·ADMIN)는 설정과 무관하게 항상 허용된다 */
public record RolePermissionSettings(String permission, List<RoleSetting> roles) {

    public record RoleSetting(@NotBlank String role, @NotNull Boolean allowed) {}

    public record UpdateRequest(@NotNull @Valid List<RoleSetting> roles) {}
}
