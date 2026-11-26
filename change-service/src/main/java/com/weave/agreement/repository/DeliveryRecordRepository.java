package com.weave.agreement.repository;

import com.weave.agreement.entity.DeliveryRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface DeliveryRecordRepository extends JpaRepository<DeliveryRecord, UUID> {
    List<DeliveryRecord> findByInternalApprovalIdInOrderBySentAtAsc(Collection<UUID> internalApprovalIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<DeliveryRecord> findWithLockByDeliveryRecordId(UUID deliveryRecordId);
}
