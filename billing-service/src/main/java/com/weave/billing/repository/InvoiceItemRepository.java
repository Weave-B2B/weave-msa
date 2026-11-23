package com.weave.billing.repository;

import com.weave.billing.entity.InvoiceItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItem, UUID> {
    List<InvoiceItem> findByInvoiceDraftInvoiceDraftId(UUID draftId);
    @Query("select coalesce(sum(i.billedAmount), 0) from InvoiceItem i join BillingRecord r on r.invoiceDraft = i.invoiceDraft where i.billingCandidate.billingCandidateId = :candidateId")
    BigDecimal sumIssuedByCandidateId(@Param("candidateId") UUID candidateId);
}
