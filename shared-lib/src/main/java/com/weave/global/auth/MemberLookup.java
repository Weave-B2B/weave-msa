package com.weave.global.auth;

import java.util.UUID;

/** 세션과 회사 멤버십을 소유한 identity-service에 대한 조회 계약이다. */
public interface MemberLookup {

    /**
     * 사용자·세션·회사의 현재 상태를 조회한다.
     * ACTIVE_MEMBER는 정상 결과, INACTIVE_SESSION은 401, NOT_MEMBER는 403으로 처리한다.
     * 구현체는 null을 반환하면 안 된다.
     * 원본 역할은 OWNER, ADMIN, COMPANY_ADMIN을 ADMIN으로, PM, PROJECT_MANAGER를 PM으로,
     * 빈 역할은 접근 거부로, 그 밖의 역할은 MEMBER로 변환해야 한다.
     * 향후 구현은 identity-service의 GET /internal/v1/auth/members?userId=&sessionId=&companyId=를 호출한다.
     * 캐시는 두지 않는다 (로그아웃·역할 변경 즉시 반영). 호출 부담이 문제가 되면 이 인터페이스를 감싸는 캐시 구현을 추가한다.
     */
    MemberLookupResult find(UUID userId, UUID sessionId, UUID companyId);

    /** 활성 세션과 회사 멤버십 조회 결과다. */
    record MemberLookupResult(UUID companyMemberId, CompanyRole companyRole, LookupStatus status) {
        public MemberLookupResult(UUID companyMemberId, CompanyRole companyRole) {
            this(companyMemberId, companyRole, LookupStatus.ACTIVE_MEMBER);
        }

        public MemberLookupResult {
            if (status == null || (status == LookupStatus.ACTIVE_MEMBER && (companyMemberId == null || companyRole == null))) {
                throw new IllegalArgumentException("멤버 조회 결과의 상태와 활성 멤버 정보가 올바르지 않습니다.");
            }
        }

        public static MemberLookupResult inactiveSession() {
            return new MemberLookupResult(null, null, LookupStatus.INACTIVE_SESSION);
        }

        public static MemberLookupResult notMember() {
            return new MemberLookupResult(null, null, LookupStatus.NOT_MEMBER);
        }
    }

    /** 조회 결과의 인증·인가 상태다. */
    enum LookupStatus {
        ACTIVE_MEMBER,
        INACTIVE_SESSION,
        NOT_MEMBER
    }
}
