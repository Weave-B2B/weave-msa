package com.weave.integration.change;

import com.weave.common.facade.CommonFacade;
import com.weave.common.dto.ChangeRequestAction;
import com.weave.run.integration.RunAuthorizationGateway;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

/**
 * 루트 앱에서만 사용하는 연결 구현. 변경 처리 모듈로 옮기지 않는다.
 * 분리 전에는 기존 Facade의 권한 검사와 트랜잭션 참여 방식을 유지한다.
 */
@Component
@Primary
@RequiredArgsConstructor
public class FacadeRunAuthorizationGateway implements RunAuthorizationGateway {
    private final CommonFacade commonFacade;

    @Override
    public void assertProjectAccess(UUID actorMemberId, UUID projectId) {
        commonFacade.assertProjectAccess(actorMemberId, projectId);
    }

    @Override
    public void assertCanApprove(UUID actorMemberId, UUID projectId) {
        commonFacade.assertCanApprove(actorMemberId, projectId);
    }

    @Override
    public void assertCanReadChangeRequest(UUID actorMemberId, UUID projectId) {
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
    }

    @Override
    public void assertCanAnalyzeChangeRequest(UUID actorMemberId, UUID projectId) {
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.ANALYZE);
    }
}
