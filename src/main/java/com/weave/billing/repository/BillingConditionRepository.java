package com.weave.billing.repository;

import com.weave.billing.entity.BillingCondition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;

public interface BillingConditionRepository extends JpaRepository<BillingCondition, UUID> {
    List<BillingCondition> findByChangeAgreementId(UUID changeAgreementId);
}
