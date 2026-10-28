package com.weave.agreement.repository;

import com.weave.agreement.entity.CustomerResponse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Collection;
import java.util.List;

public interface CustomerResponseRepository extends JpaRepository<CustomerResponse, UUID> {
    List<CustomerResponse> findByDeliveryRecordDeliveryRecordIdInOrderByResponseConfirmedAtAsc(
            Collection<UUID> deliveryRecordIds);
    boolean existsByDeliveryRecordDeliveryRecordIdAndResponseStatus(UUID deliveryRecordId,
            com.weave.agreement.domain.CustomerResponseStatus status);
}
