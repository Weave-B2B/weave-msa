package com.weave.changerequest.controller;

import com.weave.changerequest.service.ChangeRequestViewService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

/** 신규 변경 요청 알림 (로그인 사용자 본인 기준): 읽음 기록·사이드바 신규 수 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ChangeRequestViewController {

    private final ChangeRequestViewService viewService;

    @PutMapping("/projects/{projectId}/change-requests/{changeRequestId}/view")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markViewed(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                           @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        viewService.markViewed(projectId, changeRequestId, requireActor(actor));
    }

    @GetMapping("/change-requests/new-count")
    public NewCountResponse countNew(
            @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        // 전체 수는 프로젝트별 수의 합과 같다 (같은 조건으로 센다). 한 번 세어 둘 다 내려준다
        Map<UUID, Long> byProject = viewService.countNewByProject(requireActor(actor));
        long total = byProject.values().stream().mapToLong(Long::longValue).sum();
        return new NewCountResponse(total, byProject, viewService.countNewInquiriesByProject(requireActor(actor)));
    }

    /**
     * count: 전체 신규 수, byProject: 프로젝트 ID별 신규 수 (신규가 없는 프로젝트는 빠진다),
     * inquiryByProject: byProject 중 문의·일정 수 (#147, 없는 프로젝트는 빠진다. 변경요청 = byProject - inquiryByProject)
     */
    public record NewCountResponse(long count, Map<UUID, Long> byProject, Map<UUID, Long> inquiryByProject) {
    }

    private static UUID requireActor(UUID actor) {
        if (actor == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        return actor;
    }
}
