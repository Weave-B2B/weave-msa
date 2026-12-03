package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** change_request_favorite — 회사 구성원별 변경 요청 즐겨찾기 */
@Entity
@Table(name = "change_request_favorite",
        uniqueConstraints = @UniqueConstraint(name = "uk_change_request_favorite_member",
                columnNames = {"company_member_id", "change_request_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequestFavorite {

    @Id
    @Column(name = "change_request_favorite_id", nullable = false, updatable = false)
    private UUID changeRequestFavoriteId;

    @Column(name = "change_request_id", nullable = false, updatable = false)
    private UUID changeRequestId;

    // G파트 company_member는 UUID로만 참조한다.
    @Column(name = "company_member_id", nullable = false, updatable = false)
    private UUID companyMemberId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}
