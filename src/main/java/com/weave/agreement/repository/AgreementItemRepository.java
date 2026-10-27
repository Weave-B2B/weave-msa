package com.weave.agreement.repository;

import com.weave.agreement.entity.AgreementItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AgreementItemRepository extends JpaRepository<AgreementItem, UUID> {
}
