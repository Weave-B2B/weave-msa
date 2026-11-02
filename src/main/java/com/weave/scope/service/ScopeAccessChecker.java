package com.weave.scope.service;

import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.exception.ScopeErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * C파트 API 공통 확인: G 프로젝트 접근 권한 → B 요청 항목 소속 → 검토 버전 동결
 *
 * 권한을 먼저 확인한다 (권한 없는 사람에게 항목이 있는지 알려 주지 않기 위해).
 * 다른 프로젝트의 항목은 존재를 숨기기 위해 없는 항목과 같은 404로 응답한다.
 */
@Component
@RequiredArgsConstructor
public class ScopeAccessChecker {

    private final CommonFacade commonFacade;
    private final ChangeRequestFacade changeRequestFacade;

    /** 조회용: 권한 + 항목이 경로 프로젝트 소속인지 */
    public RequestItemContext requireItem(UUID actorMemberId, UUID projectId, UUID requestItemId) {
        // 없는 구성원 401, 비활성·프로젝트 구성원 아님 403 (G)
        commonFacade.assertProjectAccess(actorMemberId, projectId);
        // 없는 항목 404, 데이터 불일치 409 (B)
        RequestItemContext context = changeRequestFacade.getRequestItemContext(requestItemId);
        if (!projectId.equals(context.projectId())) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "요청 항목을 찾을 수 없습니다.");
        }
        return context;
    }

    /** 변경용: 조회용 확인 + 검토 버전이 동결되지 않았는지 */
    public RequestItemContext requireEditableItem(UUID actorMemberId, UUID projectId, UUID requestItemId) {
        RequestItemContext context = requireItem(actorMemberId, projectId, requestItemId);
        if (context.frozen()) {
            throw new BusinessException(ScopeErrorCode.REVIEW_VERSION_FROZEN);
        }
        return context;
    }
}
