package com.weave.billing.repository;

import com.weave.billing.entity.InvoiceDraft;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface InvoiceDraftRepository extends JpaRepository<InvoiceDraft, UUID> {
    List<InvoiceDraft> findByProjectIdOrderByCreatedAtDesc(UUID projectId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InvoiceDraft> findWithLockByInvoiceDraftId(UUID id);
}
