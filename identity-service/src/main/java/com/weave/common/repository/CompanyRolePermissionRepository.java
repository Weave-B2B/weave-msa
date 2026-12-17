package com.weave.common.repository;

import com.weave.common.entity.CompanyRolePermission;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyRolePermissionRepository extends JpaRepository<CompanyRolePermission, UUID> {
    List<CompanyRolePermission> findAllByCompanyIdAndPermission(UUID companyId, String permission);

    Optional<CompanyRolePermission> findByCompanyIdAndPermissionAndProjectRole(UUID companyId, String permission, String projectRole);
}
