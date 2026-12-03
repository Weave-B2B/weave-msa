package com.weave.project.repository;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface BaselineRepository extends JpaRepository<Baseline, UUID> {

    Optional<Baseline> findFirstByProjectAndBaselineStatus(Project project, BaselineStatus baselineStatus);

    @Query("select coalesce(max(b.baselineVersionNo), 0) from Baseline b where b.project = :project")
    int findMaxVersionNo(@Param("project") Project project);

    Page<Baseline> findByProject(Project project, Pageable pageable);

    /** 기준선 이력 (휴지통 제외) */
    Page<Baseline> findByProjectAndDeletedAtIsNull(Project project, Pageable pageable);

    /** 휴지통 */
    java.util.List<Baseline> findByProjectAndDeletedAtIsNotNullOrderByDeletedAtDesc(Project project);

    /** 변경 합의나 판단 검토 기록이 이 기준선을 근거로 썼는지 (다른 모듈 테이블이라 직접 조회) */
    @Query(nativeQuery = true, value = "select (exists(select 1 from change_agreement where baseline_id = :id) "
            + "or exists(select 1 from review_version where baseline_id = :id))")
    boolean isUsedAsEvidence(@Param("id") UUID baselineId);

    /** 가장 최근 기준선 (현재 기준선이 없을 때, 종료된 기준선을 이전 기준선으로 본다) */
    Optional<Baseline> findFirstByProjectOrderByBaselineVersionNoDesc(Project project);

    Optional<Baseline> findByBaselineIdAndProject(UUID baselineId, Project project);

    Optional<Baseline> findByChangeAgreementId(UUID changeAgreementId);

    Optional<Baseline> findByProjectAndBaselineVersionNo(Project project, Integer baselineVersionNo);

    /** ProjectFacade: 다른 파트에 현재 기준선을 알려줄 때 */
    Optional<Baseline> findFirstByProjectProjectIdAndBaselineStatus(UUID projectId, BaselineStatus baselineStatus);

    /** ProjectFacade: 기준선이 그 프로젝트 소속인지 확인 */
    boolean existsByBaselineIdAndProjectProjectId(UUID baselineId, UUID projectId);
    @org.springframework.data.jpa.repository.Query("select b from Baseline b join fetch b.project where b.project.projectId in :projectIds and b.baselineStatus = :status")
    java.util.List<Baseline> findActiveForProjects(@org.springframework.data.repository.query.Param("projectIds") java.util.Collection<java.util.UUID> projectIds,@org.springframework.data.repository.query.Param("status") com.weave.project.entity.enums.BaselineStatus status);
}
