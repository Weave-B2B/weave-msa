package com.weave.billing.repository;

import com.weave.billing.entity.AcceptanceRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Optional;

public interface AcceptanceRecordRepository extends JpaRepository<AcceptanceRecord, UUID> {
    Optional<AcceptanceRecord> findFirstByExecutionExecutionIdOrderByAcceptanceConfirmedAtDesc(UUID executionId);
}
