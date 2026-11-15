package com.weave.estimate.controller;

import com.weave.estimate.dto.ImpactAnalysisDtos.ImpactAnalysisRequestResponse;
import com.weave.estimate.dto.ImpactAnalysisDtos.ImpactAnalysisStatusResponse;
import com.weave.estimate.service.ImpactAnalysisService;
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

/** D 영향 산정(Agent 3) 단독 실행·상태 조회. 산정 결과(견적 라인)는 EST-READ(/api/v1/estimates/reviews/{id})로 조회한다 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/impact-analysis")
@RequiredArgsConstructor
public class ImpactAnalysisController {

    private final ImpactAnalysisService impactAnalysisService;

    // 비동기라 202와 분석 ID를 돌려준다
    @PostMapping
    public ResponseEntity<ImpactAnalysisRequestResponse> request(@PathVariable UUID projectId,
                                                                 @PathVariable UUID changeRequestId,
                                                                 CurrentMember member) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(impactAnalysisService.request(projectId, changeRequestId, member.companyMemberId()));
    }

    @GetMapping
    public ImpactAnalysisStatusResponse status(@PathVariable UUID projectId,
                                               @PathVariable UUID changeRequestId,
                                               CurrentMember member) {
        return impactAnalysisService.findStatus(projectId, changeRequestId, member.companyMemberId());
    }
}
