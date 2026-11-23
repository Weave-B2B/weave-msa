package com.weave.billing.repository;

import com.weave.billing.entity.Execution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Optional;
import java.util.List;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface ExecutionRepository extends JpaRepository<Execution, UUID> {
    Optional<Execution> findByAgreementItemId(UUID agreementItemId);
    List<Execution> findByAgreementItemIdIn(List<UUID> ids);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Execution> findWithLockByExecutionId(UUID executionId);
}
