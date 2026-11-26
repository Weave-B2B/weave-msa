package com.weave.integration.change;

import com.weave.common.dto.ChangeRequestAction;
import com.weave.common.facade.CommonFacade;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

/** 루트 앱 전용 연결 구현. 기존 권한 검사와 예외를 그대로 유지한다. */
@Component
@Primary
@RequiredArgsConstructor
public class FacadeEstimateAuthorizationGateway implements EstimateAuthorizationGateway {
    private final CommonFacade commonFacade;

    @Override
    public void assertCanReadChangeRequest(UUID actorMemberId, UUID projectId) {
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
    }

    @Override
    public void assertCanAnalyzeChangeRequest(UUID actorMemberId, UUID projectId) {
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.ANALYZE);
    }

    @Override
    public void assertProjectAccess(UUID actorMemberId, UUID projectId) {
        commonFacade.assertProjectAccess(actorMemberId, projectId);
    }

    @Override
    public void assertCanApprove(UUID actorMemberId, UUID projectId) {
        commonFacade.assertCanApprove(actorMemberId, projectId);
    }
}
