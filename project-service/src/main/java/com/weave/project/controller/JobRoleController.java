package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.JobRoleCreateRequest;
import com.weave.project.dto.JobRoleCreateResponse;
import com.weave.project.dto.JobRoleListResponse;
import com.weave.project.service.JobRoleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A. 직무 (A-28, A-29) — 회사 단위
 */
@RestController
@RequestMapping("/api/v1/job-roles")
@RequiredArgsConstructor
public class JobRoleController {

    private final JobRoleService jobRoleService;

    /** A-29 직무 등록 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public JobRoleCreateResponse create(CurrentMember member, @Valid @RequestBody JobRoleCreateRequest request) {
        return jobRoleService.create(member, request);
    }

    /** A-28 직무 목록 */
    @GetMapping
    public JobRoleListResponse list(CurrentMember member) {
        return jobRoleService.list(member);
    }
}
