package com.weave.agreement.repository;

import com.weave.agreement.entity.AgreementItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;
import java.util.Collection;

public interface AgreementItemRepository extends JpaRepository<AgreementItem, UUID> {
    List<AgreementItem> findByChangeAgreementChangeAgreementId(UUID agreementId);
    boolean existsByStableItemKeyIn(Collection<UUID> stableItemKeys);
}
