package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.BaselineCreateRequest;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.BaselineDetailResponse;
import com.weave.project.dto.BaselineSummaryResponse;
import com.weave.project.dto.CurrentBaselineResponse;
import com.weave.project.service.BaselineService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * A. 기준선 (A-15 ~ A-18)
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/baselines")
@RequiredArgsConstructor
public class BaselineController {

    private final BaselineService baselineService;

    /** A-18 기준선 변경 (새 기준선 생성) */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BaselineCreateResponse create(@PathVariable UUID projectId, CurrentMember member,
                                         @Valid @RequestBody BaselineCreateRequest request) {
        return baselineService.create(projectId, member, request);
    }

    /** A-15 현재 기준선 */
    @GetMapping("/current")
    public CurrentBaselineResponse getCurrent(@PathVariable UUID projectId, CurrentMember member) {
        return baselineService.getCurrent(projectId, member);
    }

    /** A-16 기준선 이력 */
    @GetMapping
    public PageResponse<BaselineSummaryResponse> list(@PathVariable UUID projectId, CurrentMember member,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return baselineService.list(projectId, member, page, size);
    }

    /** A-17 기준선 상세 */
    @GetMapping("/{baselineId}")
    public BaselineDetailResponse get(@PathVariable UUID projectId, @PathVariable UUID baselineId,
                                      CurrentMember member) {
        return baselineService.get(projectId, baselineId, member);
    }
}
