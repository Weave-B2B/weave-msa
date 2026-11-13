package com.weave.common.ai.controller;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.common.ai.service.Agent1DecompositionService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI Agent 1 요청 구조화(Decomposition) 실행 컨트롤러.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}")
@RequiredArgsConstructor
public class Agent1Controller {

    private final Agent1DecompositionService agent1DecompositionService;

    /**
     * 특정 검토 버전에 대해 Agent 1 요청 분해를 실행하고 추출된 항목을 반영한다.
     */
    @PostMapping("/review-versions/{reviewVersionId}/decompose")
    public ResponseEntity<ReviewDetailResponse> decompose(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @PathVariable("reviewVersionId") UUID reviewVersionId,
            @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actorMemberId
    ) {
        ReviewDetailResponse response = agent1DecompositionService.decomposeAndSave(
                projectId, changeRequestId, reviewVersionId, actorMemberId
        );
        return ResponseEntity.ok(response);
    }
}
