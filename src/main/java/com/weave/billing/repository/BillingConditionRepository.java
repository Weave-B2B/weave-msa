package com.weave.billing.repository;

import com.weave.billing.entity.BillingCondition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface BillingConditionRepository extends JpaRepository<BillingCondition, UUID> {
    List<BillingCondition> findByChangeAgreementId(UUID changeAgreementId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<BillingCondition> findWithLockByBillingConditionId(UUID billingConditionId);
}
