package com.weave.estimate.integration;

import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedEstimateAuthorizationGateway implements EstimateAuthorizationGateway {
    private BusinessException unavailable() { return new BusinessException(EstimateErrorCode.EXTERNAL_NOT_CONNECTED); }
    public void assertCanReadChangeRequest(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanAnalyzeChangeRequest(UUID actor, UUID project) { throw unavailable(); }
    public void assertProjectAccess(UUID actor, UUID project) { throw unavailable(); }
    public void assertCanApprove(UUID actor, UUID project) { throw unavailable(); }
    public java.util.List<MemberSummary> getApprovers(UUID project) { throw unavailable(); }
}
