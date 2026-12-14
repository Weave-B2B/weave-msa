package com.weave.project.entity.enums;

/** 직무 코드 (job_role.job_role_code). 선언 순서 = 화면 정렬 순서 */
public enum JobRoleCode {
    PM,
    UX,
    FE,
    BE,
    QA,
    AI,
    INFRA,
    SEC,
    DEVOPS,
    DBA,
    SRE;

    /** Only the original five roles are mandatory for a complete rate card. */
    public static java.util.EnumSet<JobRoleCode> requiredRoles() {
        return java.util.EnumSet.of(PM, UX, FE, BE, QA);
    }
}
