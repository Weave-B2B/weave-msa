package com.weave.project.repository;

import com.weave.project.entity.JobRole;
import com.weave.project.entity.enums.JobRoleCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JobRoleRepository extends JpaRepository<JobRole, UUID> {

    @Modifying
    @Query(value = "INSERT INTO company_rate_card_lock(company_id) VALUES (:companyId) ON CONFLICT DO NOTHING", nativeQuery = true)
    void ensureCompanyLock(@Param("companyId") UUID companyId);

    @Query(value = "SELECT company_id FROM company_rate_card_lock WHERE company_id = :companyId FOR UPDATE", nativeQuery = true)
    UUID lockCompany(@Param("companyId") UUID companyId);

    boolean existsByCompanyIdAndJobRoleCode(UUID companyId, JobRoleCode jobRoleCode);

    List<JobRole> findByCompanyId(UUID companyId);

    List<JobRole> findByCompanyIdAndJobRoleIdIn(UUID companyId, Collection<UUID> jobRoleIds);

    /** ProjectFacade: 직무가 그 회사 소속인지 확인 */
    boolean existsByJobRoleIdAndCompanyId(UUID jobRoleId, UUID companyId);
}
