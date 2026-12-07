package com.weave.common.repository;

import com.weave.common.entity.Company;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CompanyRepository extends JpaRepository<Company, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select c from Company c where c.companyId = :id")
    java.util.Optional<Company> findForMembershipChange(@org.springframework.data.repository.query.Param("id") UUID id);

}
