package com.weave.integration.repository;

import com.weave.integration.entity.IntegrationProvider;
import com.weave.integration.entity.ProjectIntegrationMapping;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectIntegrationMappingRepository extends JpaRepository<ProjectIntegrationMapping, UUID> {

    Optional<ProjectIntegrationMapping> findByProjectIdAndCompanyMemberIdAndProvider(
            UUID projectId, UUID companyMemberId, IntegrationProvider provider);

    List<ProjectIntegrationMapping> findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(
            UUID companyMemberId, IntegrationProvider provider);

    Optional<ProjectIntegrationMapping> findByProjectIdAndProviderAndSharedWithProjectTrue(
            UUID projectId, IntegrationProvider provider);

    void deleteAllByCompanyMemberIdAndProvider(UUID companyMemberId, IntegrationProvider provider);
}
