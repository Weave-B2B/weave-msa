package com.weave.common.controller;

import com.weave.common.dto.RolePermissionSettings;
import com.weave.common.service.RolePermissionSettingService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** 설정 > 권한 설정: 프로젝트 역할별 노출 권한 (예: cost-read) */
@RestController
@RequestMapping("/api/v1/companies/{companyId}/role-permissions/{permission}")
@RequiredArgsConstructor
public class RolePermissionSettingController {
    private final RolePermissionSettingService service;

    @GetMapping
    public RolePermissionSettings get(@PathVariable UUID companyId, @PathVariable String permission,
                                      @AuthenticationPrincipal Jwt jwt) {
        return service.get(companyId, userId(jwt), permission);
    }

    @PutMapping
    public RolePermissionSettings update(@PathVariable UUID companyId, @PathVariable String permission,
                                         @Valid @RequestBody RolePermissionSettings.UpdateRequest request,
                                         @AuthenticationPrincipal Jwt jwt) {
        return service.update(companyId, userId(jwt), permission, request);
    }

    private UUID userId(Jwt jwt) {
        if (jwt == null) throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        try { return UUID.fromString(jwt.getSubject()); }
        catch (IllegalArgumentException ex) { throw new BusinessException(GlobalErrorCode.UNAUTHORIZED); }
    }
}
