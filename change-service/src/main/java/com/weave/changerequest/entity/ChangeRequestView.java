package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** change_request_view — 회사 구성원별 변경 요청 읽음 */
@Entity
@Table(name = "change_request_view",
        uniqueConstraints = @UniqueConstraint(name = "uk_change_request_view_member",
                columnNames = {"company_member_id", "change_request_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequestView {

    @Id
    @Column(name = "change_request_view_id", nullable = false, updatable = false)
    private UUID changeRequestViewId;

    @Column(name = "change_request_id", nullable = false, updatable = false)
    private UUID changeRequestId;

    // G파트 company_member는 UUID로만 참조한다.
    @Column(name = "company_member_id", nullable = false, updatable = false)
    private UUID companyMemberId;

    @Column(name = "viewed_at", nullable = false, updatable = false)
    private OffsetDateTime viewedAt;
}
