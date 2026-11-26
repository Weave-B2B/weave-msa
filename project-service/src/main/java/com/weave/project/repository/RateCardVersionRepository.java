package com.weave.project.repository;

import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardVersion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface RateCardVersionRepository extends JpaRepository<RateCardVersion, UUID> {

    @Query("select coalesce(max(r.rateCardVersionNo), 0) from RateCardVersion r where r.project = :project")
    int findMaxVersionNo(@Param("project") Project project);

    /** 현재 단가표: 적용일이 기준일 이전(포함)인 것 중 버전 번호가 가장 큰 것 */
    Optional<RateCardVersion> findFirstByProjectAndRateEffectiveDateLessThanEqualOrderByRateCardVersionNoDesc(
            Project project, LocalDate date);

    Page<RateCardVersion> findByProject(Project project, Pageable pageable);

    java.util.List<RateCardVersion> findByProjectOrderByRateCardVersionNoDesc(Project project);

    Optional<RateCardVersion> findByRateCardVersionIdAndProject(UUID rateCardVersionId, Project project);

    Optional<RateCardVersion> findByProjectAndRateCardVersionNo(Project project, Integer rateCardVersionNo);
}
