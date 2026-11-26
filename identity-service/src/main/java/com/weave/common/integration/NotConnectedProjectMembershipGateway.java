package com.weave.common.integration;

import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Fallback;

/** identity-service 단독 실행 때 프로젝트 서비스 연결 전 임시로 사용하는 구현이다. */
@Component
@Fallback
public class NotConnectedProjectMembershipGateway implements ProjectMembershipGateway {
    @Override
    public Optional<UUID> findCompanyId(UUID projectId) {
        throw new BusinessException(CommonErrorCode.EXTERNAL_NOT_CONNECTED);
    }
}
