package com.weave.agreement.repository;

import com.weave.agreement.entity.ChangeAgreement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;

public interface ChangeAgreementRepository extends JpaRepository<ChangeAgreement, UUID> {
    List<ChangeAgreement> findByProjectIdOrderByFinalizedAtAsc(UUID projectId);
    boolean existsByCustomerResponseCustomerResponseId(UUID customerResponseId);
    Optional<ChangeAgreement> findByCustomerResponseCustomerResponseId(UUID customerResponseId);
}
