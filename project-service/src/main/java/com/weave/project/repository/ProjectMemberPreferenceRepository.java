package com.weave.project.repository;

import com.weave.project.entity.ProjectMemberPreference;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ProjectMemberPreferenceRepository extends JpaRepository<ProjectMemberPreference, UUID> {
    List<ProjectMemberPreference> findAllByCompanyMemberIdAndProject_ProjectIdIn(
            UUID companyMemberId, Collection<UUID> projectIds);

    @Modifying
    @Query(value = """
            INSERT INTO project_member_preference (project_id, company_member_id, favorite)
            VALUES (:projectId, :memberId, :favorite)
            ON CONFLICT (project_id, company_member_id)
            DO UPDATE SET favorite = EXCLUDED.favorite
            """, nativeQuery = true)
    void setFavorite(@Param("projectId") UUID projectId, @Param("memberId") UUID memberId,
                     @Param("favorite") boolean favorite);

    @Modifying
    @Query(value = """
            INSERT INTO project_member_preference (project_id, company_member_id, last_viewed_at)
            VALUES (:projectId, :memberId, :viewedAt)
            ON CONFLICT (project_id, company_member_id)
            DO UPDATE SET last_viewed_at = GREATEST(
                COALESCE(project_member_preference.last_viewed_at, EXCLUDED.last_viewed_at), EXCLUDED.last_viewed_at)
            """, nativeQuery = true)
    void recordView(@Param("projectId") UUID projectId, @Param("memberId") UUID memberId,
                    @Param("viewedAt") OffsetDateTime viewedAt);
}
