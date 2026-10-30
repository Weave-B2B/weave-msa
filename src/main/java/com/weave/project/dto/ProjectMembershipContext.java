package com.weave.project.dto;

import java.util.UUID;

/**
 * 프로젝트 구성원 관리 등 다른 모듈이 프로젝트의 최소한의 참조 정보를 사용할 때 공개하는 DTO.
 * Project 엔티티를 다른 모듈에 노출하지 않는다.
 */
public record ProjectMembershipContext(UUID projectId, UUID companyId) {
}
