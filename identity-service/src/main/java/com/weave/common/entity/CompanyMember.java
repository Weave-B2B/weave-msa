package com.weave.common.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * company_member — G파트 소유 (ERD v0.6).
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

    /** Creates an invitation record. The application service sends the invitation email. */
    public static CompanyMember newInvitation(Company company, String memberName, String memberEmail,
                                              String memberRole, boolean canApprove, UUID createdBy) {
        CompanyMember member = new CompanyMember();
        member.company = company;
        member.memberName = memberName;
        member.memberEmail = memberEmail;
        member.memberRole = memberRole;
        member.memberStatus = "INVITED";
        member.canApprove = canApprove;
        member.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        member.createdBy = createdBy;
        return member;
    }

    /** 워크스페이스를 만든 사람 — OWNER, 승인 권한 있음, 바로 ACTIVE */
    public static CompanyMember newOwner(Company company, AppUser user, String memberName, String memberEmail) {
        CompanyMember member = new CompanyMember();
        member.company = company;
        member.user = user;
        member.memberName = memberName;
        member.memberEmail = memberEmail;
        member.memberRole = "OWNER";
        member.memberStatus = "ACTIVE";
        member.canApprove = true;
        member.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        return member;
    }

    public boolean hasLeft() { return "LEFT".equalsIgnoreCase(memberStatus); }

    public void leave() { memberStatus = "LEFT"; canApprove = false; }

    public void anonymizeWithdrawnAccount() {
        leave();
        memberName = "탈퇴한 사용자";
        memberEmail = "withdrawn+" + companyMemberId + "@example.invalid";
    }

    public boolean isInvited() {
        return "INVITED".equalsIgnoreCase(memberStatus);
    }

    /** 초대 수락 — 사용자와 연결하고 ACTIVE로 바꾼다. 이름은 계정 이름으로 바꾸고, 역할·승인 권한은 초대 때 값을 그대로 쓴다 */
    public void acceptInvitation(AppUser user) {
        linkUser(user);
        this.memberStatus = "ACTIVE";
        if (user.getUserName() != null && !user.getUserName().isBlank()) {
            this.memberName = user.getUserName().trim();
        }
    }

    public void updateMembership(String memberRole, Boolean canApprove, String memberStatus) {
        if (memberRole != null && !memberRole.isBlank()) {
            this.memberRole = memberRole.trim();
        }
        if (canApprove != null) {
            this.canApprove = canApprove;
        }
        if (memberStatus != null && !memberStatus.isBlank()) {
            this.memberStatus = memberStatus.trim();
        }
    }

    /**
     * Google에서 검증한 이메일과 초대 이메일이 일치할 때, 미연결 초대 구성원을 실제 사용자와 연결한다.
     * 권한/상태 값은 변경하지 않는다.
     */
    public void linkUser(AppUser user) {
        if (this.user != null && !this.user.getUserId().equals(user.getUserId())) {
            throw new IllegalStateException("이미 다른 사용자와 연결된 회사 구성원입니다.");
        }
        this.user = user;
    }
}
