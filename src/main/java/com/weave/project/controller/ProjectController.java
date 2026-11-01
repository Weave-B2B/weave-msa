package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.ProjectCreateRequest;
import com.weave.project.dto.ProjectCreateResponse;
import com.weave.project.dto.ProjectDetailResponse;
import com.weave.project.dto.ProjectResponse;
import com.weave.project.dto.ProjectUpdateRequest;
import com.weave.project.service.ProjectService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/**
 * A. 프로젝트 및 계약 기준선 — 프로젝트 (A-04, A-06, A-07)
 */
@RestController
@RequestMapping("/api/v1/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;

    /** A-04 프로젝트 등록 */
    @PostMapping
    public ResponseEntity<ProjectCreateResponse> create(CurrentMember member,
                                                        @Valid @RequestBody ProjectCreateRequest request) {
        ProjectCreateResponse response = projectService.create(member, request);
        return ResponseEntity.created(URI.create("/api/v1/projects/" + response.projectId())).body(response);
    }

    /** A-06 프로젝트 상세 */
    @GetMapping("/{projectId}")
    public ProjectDetailResponse get(@PathVariable UUID projectId, CurrentMember member) {
        return projectService.get(projectId, member);
    }

    /** A-07 프로젝트 수정 */
    @PatchMapping("/{projectId}")
    public ProjectResponse update(@PathVariable UUID projectId, CurrentMember member,
                                  @Valid @RequestBody ProjectUpdateRequest request) {
        return projectService.update(projectId, member, request);
    }
}
