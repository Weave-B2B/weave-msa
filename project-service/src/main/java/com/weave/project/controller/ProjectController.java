package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.CustomerListResponse;
import com.weave.project.dto.ProjectCreateRequest;
import com.weave.project.dto.ProjectCreateResponse;
import com.weave.project.dto.ProjectDetailResponse;
import com.weave.project.dto.ProjectListQuery;
import com.weave.project.dto.ProjectListResponse;
import com.weave.project.dto.ProjectListSummaryResponse;
import com.weave.project.dto.ProjectListTab;
import com.weave.project.dto.ProjectResponse;
import com.weave.project.dto.ProjectScope;
import com.weave.project.dto.ProjectUpdateRequest;
import com.weave.project.service.ProjectListService;
import com.weave.project.service.ProjectService;
import com.weave.global.util.BusinessTime;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * A. 프로젝트 및 계약 기준선 — 프로젝트 (A-02 ~ A-07)
 */
@RestController
@RequestMapping("/api/v1/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;
    private final ProjectListService projectListService;

    /** A-04 프로젝트 등록 */
    @PostMapping
    public ResponseEntity<ProjectCreateResponse> create(CurrentMember member,
                                                        @Valid @RequestBody ProjectCreateRequest request) {
        ProjectCreateResponse response = projectService.create(member, request);
        return ResponseEntity.created(URI.create("/api/v1/projects/" + response.projectId())).body(response);
    }

    /** A-02 프로젝트 목록 (조회 범위·탭·고객사·기간·검색) */
    @GetMapping
    public ProjectListResponse list(CurrentMember member,
                                    @RequestParam(required = false) ProjectScope scope,
                                    @RequestParam(required = false) ProjectListTab tab,
                                    @RequestParam(required = false) String customerName,
                                    @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth period,
                                    @RequestParam(required = false) String keyword,
                                    @RequestParam(required = false) com.weave.project.entity.enums.ContractType contractType,
                                    @RequestParam(required = false) com.weave.project.dto.ProjectListSort sort,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return projectListService.list(member, new ProjectListQuery(scope, tab, customerName, period, keyword, contractType, sort),
                page, size);
    }

    /** A-03 목록 상단 요약 카드 */
    @GetMapping("/summary")
    public ProjectListSummaryResponse summary(CurrentMember member,
                                              @RequestParam(required = false) ProjectScope scope) {
        return projectListService.summary(member, scope);
    }

    /** 고객사 필터 목록 */
    @GetMapping("/customers")
    public CustomerListResponse customers(CurrentMember member, @RequestParam(required = false) ProjectScope scope) {
        return projectListService.customers(member, scope);
    }

    /** A-05 프로젝트 목록 내보내기 (CSV, 목록과 같은 조건) */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(CurrentMember member,
                                         @RequestParam(required = false) ProjectScope scope,
                                         @RequestParam(required = false) ProjectListTab tab,
                                         @RequestParam(required = false) String customerName,
                                         @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth period,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) com.weave.project.entity.enums.ContractType contractType,
                                         @RequestParam(required = false) com.weave.project.dto.ProjectListSort sort) {
        byte[] body = projectListService.export(member, new ProjectListQuery(scope, tab, customerName, period, keyword, contractType, sort));
        String filename = "프로젝트목록_" + BusinessTime.today().format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(body);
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
