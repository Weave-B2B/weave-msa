package com.weave.run.integration;

import com.weave.run.exception.RunErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedRunAuthorizationGateway implements RunAuthorizationGateway {
    private BusinessException unavailable() { return new BusinessException(RunErrorCode.EXTERNAL_NOT_CONNECTED); }
    public void assertProjectAccess(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanApprove(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanShareProjectIntegration(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanReadChangeRequest(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanAnalyzeChangeRequest(UUID actor, UUID project) { throw unavailable(); }
    public String findMemberName(UUID companyMemberId) { throw unavailable(); }
}
