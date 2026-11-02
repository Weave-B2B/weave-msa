package com.weave.scope.controller;

import com.weave.global.auth.CurrentMember;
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
 * 요청자는 G CurrentMember로 받는다 (운영: 로그인 JWT + X-Company-Id, local: X-Dev-* 헤더). 없으면 401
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

            CurrentMember member,

            @Valid @RequestBody CreateJudgmentRequest request
    ) {
        JudgmentResponse response = judgmentService.create(
                projectId,
                requestItemId,
                member.companyMemberId(),
                request
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // C-10 범위 판단 이력 조회
    @GetMapping
    public ResponseEntity<JudgmentHistoryResponse> findHistory(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("requestItemId") UUID requestItemId,

            CurrentMember member
    ) {
        return ResponseEntity.ok(judgmentService.findHistory(projectId, requestItemId, member.companyMemberId()));
    }
}
