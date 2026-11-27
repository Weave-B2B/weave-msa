package com.weave.scope.integration;

import com.weave.scope.exception.ScopeErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedScopeIdentityGateway implements ScopeIdentityGateway {
    private BusinessException unavailable() { return new BusinessException(ScopeErrorCode.EXTERNAL_NOT_CONNECTED); }
    public void assertProjectAccess(UUID actor, UUID project) { throw unavailable(); }
    public void recordAudit(AuditRecord record) { throw unavailable(); }
}
