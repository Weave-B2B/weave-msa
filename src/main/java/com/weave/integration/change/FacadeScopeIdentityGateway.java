package com.weave.integration.change;

import com.weave.common.facade.CommonFacade;
import com.weave.scope.integration.ScopeIdentityGateway;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

/** 루트 앱 전용 동기 연결. 감사 실패 시 기존과 같이 호출자 트랜잭션을 실패시킨다. */
@Component
@Primary
@RequiredArgsConstructor
public class FacadeScopeIdentityGateway implements ScopeIdentityGateway {
    private final CommonFacade commonFacade;

    @Override
    public void assertProjectAccess(UUID actorMemberId, UUID projectId) {
        commonFacade.assertProjectAccess(actorMemberId, projectId);
    }

    @Override
    public void recordAudit(AuditRecord record) {
        commonFacade.recordAudit(new com.weave.common.dto.AuditRecord(record.companyId(), record.projectId(),
                record.targetType(), record.targetId(), record.action(), record.changedBy(), record.before(),
                record.after(), record.reason(), record.occurredAt()));
    }
}
