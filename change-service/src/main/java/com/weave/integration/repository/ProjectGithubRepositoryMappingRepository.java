package com.weave.integration.repository;

import com.weave.integration.entity.ProjectGithubRepositoryMapping;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectGithubRepositoryMappingRepository
        extends JpaRepository<ProjectGithubRepositoryMapping, UUID> {

    List<ProjectGithubRepositoryMapping> findByCompanyMemberIdOrderByProjectIdAscFullNameAsc(UUID companyMemberId);

    List<ProjectGithubRepositoryMapping> findByProjectIdAndCompanyMemberIdOrderByFullNameAsc(
            UUID projectId, UUID companyMemberId);

    @EntityGraph(attributePaths = "connection")
    List<ProjectGithubRepositoryMapping> findByProjectIdAndCompanyMemberIdAndEnabledTrueOrderByFullNameAsc(
            UUID projectId, UUID companyMemberId);

    Optional<ProjectGithubRepositoryMapping> findByProjectIdAndCompanyMemberIdAndGithubRepoId(
            UUID projectId, UUID companyMemberId, Long githubRepoId);

    void deleteByCompanyMemberId(UUID companyMemberId);

    void deleteByProjectIdAndCompanyMemberId(UUID projectId, UUID companyMemberId);
}
