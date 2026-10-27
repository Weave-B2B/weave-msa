package com.weave.billing.repository;

import com.weave.billing.entity.BillingRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BillingRecordRepository extends JpaRepository<BillingRecord, UUID> {
}
