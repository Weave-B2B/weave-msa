package com.weave.project.dto;

import com.weave.project.entity.JobRole;
import com.weave.project.entity.enums.JobRoleCode;

import java.util.UUID;

public record JobRoleResponse(UUID jobRoleId, JobRoleCode jobRoleCode, String jobRoleName) {

    public static JobRoleResponse from(JobRole jobRole) {
        return new JobRoleResponse(jobRole.getJobRoleId(), jobRole.getJobRoleCode(), jobRole.getJobRoleName());
    }
}
