package com.weave.project.dto;

import com.weave.project.entity.enums.ProjectStatus;

import java.util.UUID;

/** A-04 응답 */
public record ProjectCreateResponse(UUID projectId, ProjectStatus projectStatus) {
}
