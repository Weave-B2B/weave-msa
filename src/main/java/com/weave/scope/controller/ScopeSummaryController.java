package com.weave.scope.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.dto.ScopeSummaryResponse;
import com.weave.scope.service.ScopeSummaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * CR 범위 요약 — C-11
 *
 * G의 회사·프로젝트 접근 권한 검증 완료 전에는 외부에 제공하지 않는다.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/scope-summary")
@RequiredArgsConstructor
public class ScopeSummaryController {

    private final ScopeSummaryService scopeSummaryService;

    // C-11 CR 범위 요약 조회
    @GetMapping
    public ResponseEntity<ScopeSummaryResponse> summarize(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.ok(scopeSummaryService.summarize(projectId, changeRequestId, actorMemberId));
    }

    private void requireActor(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
    }
}
