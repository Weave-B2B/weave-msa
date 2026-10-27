package com.weave.agreement.repository;

import com.weave.agreement.entity.ChangeAgreement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ChangeAgreementRepository extends JpaRepository<ChangeAgreement, UUID> {
}
