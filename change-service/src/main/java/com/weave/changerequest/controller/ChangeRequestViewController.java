package com.weave.changerequest.controller;

import com.weave.changerequest.service.ChangeRequestViewService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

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
        return new NewCountResponse(viewService.countNew(requireActor(actor)));
    }

    public record NewCountResponse(long count) {
    }

    private static UUID requireActor(UUID actor) {
        if (actor == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        return actor;
    }
}
