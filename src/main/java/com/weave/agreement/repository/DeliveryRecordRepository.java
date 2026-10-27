package com.weave.agreement.repository;

import com.weave.agreement.entity.DeliveryRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DeliveryRecordRepository extends JpaRepository<DeliveryRecord, UUID> {
}
