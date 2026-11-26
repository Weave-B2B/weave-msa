package com.weave.common.integration;

import java.util.Optional;
import java.util.UUID;

/**
 * identity-service가 프로젝트의 회사 ID만 조회하는 창구다.
 * 프로젝트 분리 후에는 프로젝트 생성 이벤트로 받은 회사 ID 사본으로 바꾼다.
 */
public interface ProjectMembershipGateway {
    Optional<UUID> findCompanyId(UUID projectId);
}
