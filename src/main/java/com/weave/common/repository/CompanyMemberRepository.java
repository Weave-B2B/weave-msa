package com.weave.common.repository;

import com.weave.common.entity.CompanyMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CompanyMemberRepository extends JpaRepository<CompanyMember, UUID> {
}
