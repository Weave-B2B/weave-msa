package com.weave.billing.repository;

import com.weave.billing.entity.ActualEffort;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;

public interface ActualEffortRepository extends JpaRepository<ActualEffort, UUID> {
    List<ActualEffort> findByExecutionExecutionId(UUID executionId);
}
