package com.weave.common.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * company_member — G파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "company_member")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CompanyMember {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "company_member_id", nullable = false, updatable = false)
    private UUID companyMemberId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Column(name = "member_name", nullable = false, length = 100)
    private String memberName;

    @Column(name = "member_email", nullable = false, length = 320)
    private String memberEmail;

    @Column(name = "member_status", nullable = false, length = 30)
    private String memberStatus;

    @Column(name = "can_approve", nullable = false)
    private Boolean canApprove;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // 작성·처리자 (company_member) — ERD상 관계선 없이 ID만 보관
    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "member_role", nullable = false, length = 30)
    private String memberRole;
}
