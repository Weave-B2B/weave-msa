package com.weave.estimate.integration;

import java.util.UUID;
import java.util.List;

/** 견적의 접근·읽기·분석·승인 권한 계약. 업무 상태 검증은 견적 서비스가 수행한다. */
public interface EstimateAuthorizationGateway {
    void assertCanReadChangeRequest(UUID actorMemberId, UUID projectId);

    void assertCanAnalyzeChangeRequest(UUID actorMemberId, UUID projectId);

    void assertProjectAccess(UUID actorMemberId, UUID projectId);

    void assertCanApprove(UUID actorMemberId, UUID projectId);
    List<MemberSummary> getApprovers(UUID projectId);
    default void validateExecutionPermission(UUID actorMemberId, UUID projectId) {
        assertCanAnalyzeChangeRequest(actorMemberId, projectId);
    }
    record MemberSummary(UUID companyMemberId, String memberName, String memberEmail) {}
}
