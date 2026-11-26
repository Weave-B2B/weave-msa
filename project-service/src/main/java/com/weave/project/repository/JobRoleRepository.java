package com.weave.project.repository;

import com.weave.project.entity.JobRole;
import com.weave.project.entity.enums.JobRoleCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JobRoleRepository extends JpaRepository<JobRole, UUID> {

    boolean existsByCompanyIdAndJobRoleCode(UUID companyId, JobRoleCode jobRoleCode);

    List<JobRole> findByCompanyId(UUID companyId);

    List<JobRole> findByCompanyIdAndJobRoleIdIn(UUID companyId, Collection<UUID> jobRoleIds);

    /** ProjectFacade: 직무가 그 회사 소속인지 확인 */
    boolean existsByJobRoleIdAndCompanyId(UUID jobRoleId, UUID companyId);
}
