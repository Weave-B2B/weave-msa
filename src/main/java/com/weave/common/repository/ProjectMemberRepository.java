package com.weave.common.repository;

import com.weave.common.entity.ProjectMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {

    // 프로젝트에 특정 회사 구성원이 활성 상태로 참여 중인지 확인
    boolean existsByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(
            UUID projectId,
            UUID companyMemberId
    );

    // 프로젝트와 회사 구성원 ID로 활성 프로젝트 멤버 조회
    Optional<ProjectMember> findByProjectIdAndCompanyMember_CompanyMemberIdAndRemovedAtIsNull(
            UUID projectId,
            UUID companyMemberId
    );

    // 여러 회사 구성원의 활성 프로젝트 참여 정보 조회
    List<ProjectMember> findAllByCompanyMember_CompanyMemberIdInAndRemovedAtIsNull(
            List<UUID> companyMemberIds
    );

    List<ProjectMember> findAllByProjectIdAndProjectRoleIgnoreCaseAndRemovedAtIsNull(
            UUID projectId, String projectRole);

    List<ProjectMember> findAllByProjectIdAndRemovedAtIsNull(UUID projectId);

    List<ProjectMember> findAllByProjectIdInAndProjectRoleIgnoreCaseAndRemovedAtIsNull(
            List<UUID> projectIds, String projectRole);

    List<ProjectMember> findAllByCompanyMember_CompanyMemberIdAndRemovedAtIsNull(UUID companyMemberId);

    Optional<ProjectMember> findFirstByProjectIdAndCompanyMember_CompanyMemberIdOrderByCreatedAtDesc(
            UUID projectId, UUID companyMemberId);

    Optional<ProjectMember> findByProjectMemberIdAndProjectId(UUID projectMemberId, UUID projectId);
}
