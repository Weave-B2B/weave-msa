package com.weave.run.integration;

import java.util.UUID;

/** Run 업무가 요구하는 권한 계약. 인증·조직의 구현이나 DTO를 노출하지 않는다. */
public interface RunAuthorizationGateway {
    void assertProjectAccess(UUID actorMemberId, UUID projectId);

    void assertCanApprove(UUID actorMemberId, UUID projectId);

    void assertCanShareProjectIntegration(UUID actorMemberId, UUID projectId);

    void assertCanReadChangeRequest(UUID actorMemberId, UUID projectId);

    void assertCanAnalyzeChangeRequest(UUID actorMemberId, UUID projectId);

    String findMemberName(UUID companyMemberId);
}
