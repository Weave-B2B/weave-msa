package com.weave.common.repository;
import com.weave.common.entity.CompanyMemberEmailVerification;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface CompanyMemberEmailVerificationRepository extends JpaRepository<CompanyMemberEmailVerification,UUID> {}
