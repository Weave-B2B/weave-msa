package com.weave.common.facade;

import com.weave.common.service.RolePermissionSettingService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 회사별 노출 권한 판별의 모듈 간 진입점 */
@Component
@RequiredArgsConstructor
public class RolePermissionFacade {
    private final RolePermissionSettingService settings;

    /** 원가를 볼 수 없으면 FORBIDDEN */
    public void assertCanReadCost(UUID companyMemberId, UUID projectId) {
        if (!settings.canReadCost(companyMemberId, projectId)) throw new BusinessException(GlobalErrorCode.FORBIDDEN);
    }
}
