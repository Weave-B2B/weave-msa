package com.weave.scope.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.dto.CreateJudgmentRequest;
import com.weave.scope.dto.JudgmentHistoryResponse;
import com.weave.scope.dto.JudgmentResponse;
import com.weave.scope.service.JudgmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * 범위 판단 (pm_judgment) — C-09, C-10
 *
 * G의 회사·프로젝트 접근 권한 검증 완료 전에는 외부에 제공하지 않는다.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/request-items/{requestItemId}/judgments")
@RequiredArgsConstructor
public class JudgmentController {

    private final JudgmentService judgmentService;

    // C-09 범위 판단 확정
    @PostMapping
    public ResponseEntity<JudgmentResponse> create(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("requestItemId") UUID requestItemId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @Valid @RequestBody CreateJudgmentRequest request
    ) {
        requireActor(actorMemberId);

        JudgmentResponse response = judgmentService.create(
                projectId,
                requestItemId,
                actorMemberId,
                request
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // C-10 범위 판단 이력 조회
    @GetMapping
    public ResponseEntity<JudgmentHistoryResponse> findHistory(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("requestItemId") UUID requestItemId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.ok(judgmentService.findHistory(projectId, requestItemId, actorMemberId));
    }

    private void requireActor(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
    }
}
