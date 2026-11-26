package com.weave.common.ai.controller;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.DecompositionStatusResponse;
import com.weave.common.ai.service.Agent1DecompositionService;
import com.weave.global.auth.CurrentMember;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI Agent 1 요청 구조화(Decomposition) 컨트롤러.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/review-versions/{reviewVersionId}")
@RequiredArgsConstructor
public class Agent1Controller {

    private final Agent1DecompositionService agent1DecompositionService;

    /**
     * 동기 항목 분해 (기존 화면 호환). 긴 요청은 AI 응답 대기 시간 제한에 걸릴 수 있다 → 비동기 API를 쓴다.
     */
    @PostMapping("/decompose")
    public ResponseEntity<ReviewDetailResponse> decompose(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @PathVariable("reviewVersionId") UUID reviewVersionId,
            CurrentMember member
    ) {
        return ResponseEntity.ok(agent1DecompositionService.decomposeAndSave(
                projectId, changeRequestId, reviewVersionId, member.companyMemberId()));
    }

    /**
     * 비동기 항목 분해 요청. 202와 분석 ID를 돌려주고, 진행 상태는 GET /decompositions/latest로 조회한다.
     * 완료되면 항목이 검토 버전에 저장된다.
     */
    @PostMapping("/decompositions")
    public ResponseEntity<AiJobView> requestDecomposition(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @PathVariable("reviewVersionId") UUID reviewVersionId,
            CurrentMember member
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(agent1DecompositionService.requestDecomposition(
                projectId, changeRequestId, reviewVersionId, member.companyMemberId()));
    }

    /** 최근 항목 분해 진행 상태 */
    @GetMapping("/decompositions/latest")
    public ResponseEntity<DecompositionStatusResponse> getLatestDecomposition(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @PathVariable("reviewVersionId") UUID reviewVersionId,
            CurrentMember member
    ) {
        return ResponseEntity.ok(agent1DecompositionService.getDecompositionStatus(
                projectId, changeRequestId, reviewVersionId, member.companyMemberId()));
    }
}
