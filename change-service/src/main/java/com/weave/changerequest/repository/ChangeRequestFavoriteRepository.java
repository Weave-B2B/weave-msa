package com.weave.changerequest.repository;

import com.weave.changerequest.entity.ChangeRequestFavorite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ChangeRequestFavoriteRepository extends JpaRepository<ChangeRequestFavorite, UUID> {

    /** 즐겨찾기 추가 (이미 있으면 그대로 둔다) */
    @Modifying
    @Query(value = """
            INSERT INTO change_request_favorite (change_request_favorite_id, change_request_id, company_member_id, created_at)
            VALUES (gen_random_uuid(), :changeRequestId, :memberId, now())
            ON CONFLICT (company_member_id, change_request_id) DO NOTHING
            """, nativeQuery = true)
    void add(@Param("changeRequestId") UUID changeRequestId, @Param("memberId") UUID memberId);

    @Modifying
    @Query("delete from ChangeRequestFavorite f where f.changeRequestId = :changeRequestId and f.companyMemberId = :memberId")
    void remove(@Param("changeRequestId") UUID changeRequestId, @Param("memberId") UUID memberId);

    /** 목록 요청 중 이 구성원이 즐겨찾기한 요청 */
    @Query("select f.changeRequestId from ChangeRequestFavorite f where f.companyMemberId = :memberId and f.changeRequestId in :changeRequestIds")
    List<UUID> findFavoriteIds(@Param("memberId") UUID memberId, @Param("changeRequestIds") Collection<UUID> changeRequestIds);
}
