package com.weave.project.dto;

import java.util.List;

/** A-28 직무 목록 */
public record JobRoleListResponse(List<JobRoleResponse> content) {
}
