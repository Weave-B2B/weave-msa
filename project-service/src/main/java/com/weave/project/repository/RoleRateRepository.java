package com.weave.project.repository;

import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.RoleRate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface RoleRateRepository extends JpaRepository<RoleRate, UUID> {

    @Query("select r from RoleRate r join fetch r.jobRole where r.rateCardVersion = :version")
    List<RoleRate> findWithJobRoleByRateCardVersion(@Param("version") RateCardVersion version);

    @Query("""
            select r from RoleRate r join fetch r.rateCardVersion v
            where r.roleRateId in :ids and v.project.projectId = :projectId
            """)
    List<RoleRate> findAppliedRates(@Param("ids") Collection<UUID> ids, @Param("projectId") UUID projectId);

    /** [rateCardVersionId(UUID), 직무 수(Long)] */
    @Query("select r.rateCardVersion.rateCardVersionId, count(distinct r.jobRole) from RoleRate r "
            + "where r.rateCardVersion in :versions group by r.rateCardVersion.rateCardVersionId")
    List<Object[]> countByRateCardVersions(@Param("versions") Collection<RateCardVersion> versions);
}
