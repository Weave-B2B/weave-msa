package com.weave.scope.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.dto.ScopeAnalysisComparisonResponse;
import com.weave.scope.dto.ScopeAnalysisHistoryResponse;
import com.weave.scope.dto.ScopeAnalysisRequestResponse;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.service.ScopeAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * AI 범위 분석 — C-01, C-02, C-04, C-12
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/scope-analysis")
@RequiredArgsConstructor
public class ScopeAnalysisController {

    private final ScopeAnalysisService scopeAnalysisService;

    // C-01 범위 분석 실행. 분석은 비동기라 202와 분석 ID를 돌려주고, 결과는 C-04로 조회한다
    @PostMapping
    public ResponseEntity<ScopeAnalysisRequestResponse> requestAnalysis(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(scopeAnalysisService.requestAnalysis(projectId, changeRequestId, actorMemberId));
    }

    // C-04 항목별 범위 분석 결과 조회
    @GetMapping
    public ResponseEntity<ScopeAnalysisResponse> findResult(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            // 지정하면 그 분석, 없으면 현재 검토 버전의 가장 최근 완료 분석
            @RequestParam(value = "aiAnalysisId", required = false) UUID aiAnalysisId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.ok(scopeAnalysisService.findResult(projectId, changeRequestId, aiAnalysisId, actorMemberId));
    }

    // C-02 범위 분석 이력 조회
    @GetMapping("/history")
    public ResponseEntity<ScopeAnalysisHistoryResponse> findHistory(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.ok(scopeAnalysisService.findHistory(projectId, changeRequestId, actorMemberId));
    }

    // C-12 범위 분석 결과 비교
    @GetMapping("/comparison")
    public ResponseEntity<ScopeAnalysisComparisonResponse> compare(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            // 둘 다 지정하거나 둘 다 비운다. 비우면 같은 CR의 최근 완료 분석 두 개
            @RequestParam(value = "baseAnalysisId", required = false) UUID baseAnalysisId,

            @RequestParam(value = "targetAnalysisId", required = false) UUID targetAnalysisId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.ok(scopeAnalysisService.compare(
                projectId, changeRequestId, baseAnalysisId, targetAnalysisId, actorMemberId));
    }

    private void requireActor(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
    }
}
