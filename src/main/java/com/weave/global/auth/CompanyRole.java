package com.weave.global.auth;

/** G가 등록할 수 있는 회사 역할. 개별 행동 권한은 G Facade가 검사한다. */
public enum CompanyRole {
    OWNER,
    ADMIN,
    COMPANY_ADMIN,
    PM,
    APPROVER,
    MEMBER
}
