package com.weave.common.repository;

import com.weave.common.entity.ProjectMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, UUID> {
    boolean existsByProjectIdAndCompanyMemberCompanyMemberIdAndRemovedAtIsNull(UUID projectId, UUID companyMemberId);
}
