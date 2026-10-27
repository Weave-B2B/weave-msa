package com.weave.billing.repository;

import com.weave.billing.entity.InvoiceDraft;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface InvoiceDraftRepository extends JpaRepository<InvoiceDraft, UUID> {
}
