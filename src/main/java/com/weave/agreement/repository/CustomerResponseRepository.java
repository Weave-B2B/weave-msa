package com.weave.agreement.repository;

import com.weave.agreement.entity.CustomerResponse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CustomerResponseRepository extends JpaRepository<CustomerResponse, UUID> {
}
