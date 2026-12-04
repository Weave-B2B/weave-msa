package com.weave.integration.repository;

import com.weave.integration.entity.ExternalOAuthConnection;
import com.weave.integration.entity.IntegrationProvider;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface ExternalOAuthConnectionRepository extends JpaRepository<ExternalOAuthConnection, UUID> {

    List<ExternalOAuthConnection> findAllByCompanyMemberIdAndProviderOrderByUpdatedAtDesc(
            UUID companyMemberId, IntegrationProvider provider);

    Optional<ExternalOAuthConnection> findByCompanyMemberIdAndProviderAndSiteId(
            UUID companyMemberId, IntegrationProvider provider, String siteId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ExternalOAuthConnection> findForUpdateByCompanyMemberIdAndProviderAndSiteId(
            UUID companyMemberId, IntegrationProvider provider, String siteId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ExternalOAuthConnection> findForUpdateByConnectionId(UUID connectionId);
}
