package com.weave.scope.service;

import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.scope.integration.ScopeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.exception.ScopeErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * C파트 API 공통 확인: G 프로젝트 접근 권한 → B 요청 항목 소속 → 검토 버전 동결 → 요청 항목 제외
 *
 * 권한을 먼저 확인한다 (권한 없는 사람에게 항목·근거가 있는지 알려 주지 않기 위해).
 * 다른 프로젝트의 항목·근거는 존재를 숨기기 위해 없는 것과 같은 404로 응답한다.
 */
@Component
@RequiredArgsConstructor
public class ScopeAccessChecker {

    private final ScopeIdentityGateway commonFacade;
    private final ChangeRequestFacade changeRequestFacade;

    /** 없는 구성원 401, 비활성·프로젝트 구성원 아님 403 (G) */
    public void requireProjectAccess(UUID actorMemberId, UUID projectId) {
        commonFacade.assertProjectAccess(actorMemberId, projectId);
    }

    /**
     * CR 기준 조회용: 권한 + CR이 경로 프로젝트 소속인지. CR의 현재 검토 버전·항목 목록을 돌려준다
     * 없는 CR은 B가 404, 다른 프로젝트의 CR은 존재를 숨기기 위해 없는 CR과 같은 404 (B와 같은 message)
     */
    public CurrentReviewItems requireChangeRequest(UUID actorMemberId, UUID projectId, UUID changeRequestId) {
        requireProjectAccess(actorMemberId, projectId);
        CurrentReviewItems current = changeRequestFacade.getCurrentReviewItems(changeRequestId);
        if (!projectId.equals(current.projectId())) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다.");
        }
        return current;
    }

    /** 요청 항목 기준 조회용: 권한 + 항목이 경로 프로젝트 소속인지 */
    public RequestItemContext requireItem(UUID actorMemberId, UUID projectId, UUID requestItemId) {
        requireProjectAccess(actorMemberId, projectId);
        return itemInProject(projectId, requestItemId,
                new BusinessException(GlobalErrorCode.NOT_FOUND, "요청 항목을 찾을 수 없습니다."));
    }

    /** 요청 항목 기준 변경용: 조회용 확인 + 검토 버전이 동결되지 않았는지 + 항목이 제외되지 않았는지 */
    public RequestItemContext requireEditableItem(UUID actorMemberId, UUID projectId, UUID requestItemId) {
        return requireEditable(requireItem(actorMemberId, projectId, requestItemId));
    }

    /**
     * 근거 기준 조회용: 근거의 요청 항목이 경로 프로젝트 소속인지 (권한은 호출 전에 requireProjectAccess로 확인)
     * 다른 프로젝트의 근거는 근거가 없는 것과 같은 404 SCOPE_EVIDENCE_NOT_FOUND
     */
    public RequestItemContext requireItemOfEvidence(UUID projectId, UUID requestItemId) {
        return itemInProject(projectId, requestItemId, new BusinessException(ScopeErrorCode.EVIDENCE_NOT_FOUND));
    }

    /** 근거 기준 변경용: 근거 기준 조회용 확인 + 검토 버전이 동결되지 않았는지 + 항목이 제외되지 않았는지 */
    public RequestItemContext requireEditableItemOfEvidence(UUID projectId, UUID requestItemId) {
        return requireEditable(requireItemOfEvidence(projectId, requestItemId));
    }

    // 없는 항목 404, 데이터 불일치 409는 B가 던진다
    private RequestItemContext itemInProject(UUID projectId, UUID requestItemId, BusinessException otherProject) {
        RequestItemContext context = changeRequestFacade.getRequestItemContext(requestItemId);
        if (!projectId.equals(context.projectId())) {
            throw otherProject;
        }
        return context;
    }

    // 동결과 제외가 겹치면 동결 오류가 먼저 나간다
    private RequestItemContext requireEditable(RequestItemContext context) {
        if (context.frozen()) {
            throw new BusinessException(ScopeErrorCode.REVIEW_VERSION_FROZEN);
        }
        if (context.retired()) {
            throw new BusinessException(ScopeErrorCode.REQUEST_ITEM_RETIRED);
        }
        return context;
    }
}
