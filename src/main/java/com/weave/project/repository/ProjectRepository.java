package com.weave.project.repository;

import com.weave.project.entity.Project;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    Optional<Project> findByProjectIdAndCompanyId(UUID projectId, UUID companyId);

    /** 버전 번호를 매기는 작업(단가표·문서 버전·기준선)은 프로젝트 행을 잠가 동시 요청을 줄 세운다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Project p where p.projectId = :projectId and p.companyId = :companyId")
    Optional<Project> findForUpdate(@Param("projectId") UUID projectId, @Param("companyId") UUID companyId);
}
