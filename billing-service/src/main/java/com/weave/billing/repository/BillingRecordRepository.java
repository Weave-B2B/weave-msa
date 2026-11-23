package com.weave.billing.repository;

import com.weave.billing.entity.BillingRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Optional;

public interface BillingRecordRepository extends JpaRepository<BillingRecord, UUID> {
    Optional<BillingRecord> findByInvoiceDraftInvoiceDraftId(UUID draftId);
    boolean existsByExternalInvoiceNumber(String number);
}
