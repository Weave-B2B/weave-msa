package com.weave.run.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.run.dto.RunProgressDtos.RunProgressResponse;
import com.weave.run.dto.orchestration.OrchestrationDtos.OrchestrationView;
import com.weave.run.dto.orchestration.OrchestrationDtos.ReanalyzeRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.RecalculateRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.StepRequest;
import com.weave.run.dto.orchestration.OrchestrationDtos.TriggerRequest;
import com.weave.run.service.OrchestrationBridgeService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 프론트엔드 연동용 AI 오케스트레이션(Agent 1 -> 2 -> 3) 공개 컨트롤러.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/orchestrations")
@RequiredArgsConstructor
public class OrchestrationController {

    private final OrchestrationBridgeService orchestrationBridgeService;
    private final com.weave.run.service.RunDiagnosticsService runDiagnosticsService;

    @GetMapping("/diagnostics")
    public ResponseEntity<com.weave.run.dto.RunDiagnostics> diagnostics(
            @PathVariable UUID projectId, @PathVariable UUID changeRequestId, CurrentMember member) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(runDiagnosticsService.get(projectId, changeRequestId, member));
    }

    /**
     * AI 분석/오케스트레이션 전체 실행 시작
     */
    @PostMapping("/start")
    public ResponseEntity<OrchestrationView> start(
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            CurrentMember member,
            @RequestBody(required = false) TriggerRequest request
    ) {
        return ResponseEntity.ok(
                orchestrationBridgeService.startOrchestration(projectId, changeRequestId, member.companyMemberId(), request)
        );
    }

    /**
     * AI 오케스트레이션 1단계 실행 (Step)
     */
    @PostMapping("/step")
    public ResponseEntity<OrchestrationView> step(
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            CurrentMember member,
            @RequestBody StepRequest request
    ) {
        return ResponseEntity.ok(
                orchestrationBridgeService.step(projectId, changeRequestId, member.companyMemberId(), request.expectedStateRevision())
        );
    }

    /**
     * 현재 오케스트레이션 진행 상태 및 결과 조회
     */
    @GetMapping("/status")
    public ResponseEntity<OrchestrationView> getStatus(
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            CurrentMember member
    ) {
        return ResponseEntity.ok(
                orchestrationBridgeService.getStatus(projectId, changeRequestId, member.companyMemberId())
        );
    }

    /**
     * 상세 실행 로그 증분 조회 (afterSeq 이후)
     */
    @GetMapping("/progress")
    public ResponseEntity<RunProgressResponse> getProgress(
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            @RequestParam(defaultValue = "0") long afterSeq,
            CurrentMember member
    ) {
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(orchestrationBridgeService.getProgress(projectId, changeRequestId, member.companyMemberId(), afterSeq));
    }

    /**
     * 새 유효 단가표 및 승인 엑셀로 기존 Run의 계산 컨텍스트를 갱신하고 재산정
     */
    @PostMapping("/recalculate")
    public ResponseEntity<OrchestrationView> recalculate(
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            CurrentMember member,
            @RequestBody(required = false) RecalculateRequest request
    ) {
        return ResponseEntity.ok(
                orchestrationBridgeService.recalculateWithRateCard(
                        projectId, changeRequestId, member.companyMemberId(), request)
        );
    }
    @PostMapping("/answers")
    public ResponseEntity<OrchestrationView> answer(@PathVariable UUID projectId,
            @PathVariable UUID changeRequestId, CurrentMember member,
            @jakarta.validation.Valid @RequestBody com.weave.run.dto.orchestration.OrchestrationDtos.AnswerRequest request) {
        return ResponseEntity.ok(orchestrationBridgeService.answer(projectId, changeRequestId, member.companyMemberId(), request));
    }

    @PostMapping("/final-review")
    public ResponseEntity<OrchestrationView> review(@PathVariable UUID projectId,
            @PathVariable UUID changeRequestId, CurrentMember member,
            @jakarta.validation.Valid @RequestBody com.weave.run.dto.orchestration.OrchestrationDtos.ReviewRequest request) {
        return ResponseEntity.ok(orchestrationBridgeService.review(projectId, changeRequestId, member.companyMemberId(), request));
    }

    /** PM의 'AI 재분석': 1차 결과에 PM이 바꾼 내용을 반영해 영향 산정·문서 초안부터 다시 만든다 */
    @PostMapping("/reanalyze")
    public ResponseEntity<OrchestrationView> reanalyze(@PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            @RequestBody(required = false) ReanalyzeRequest request,
            CurrentMember member) {
        return ResponseEntity.ok(orchestrationBridgeService.reanalyze(
                projectId, changeRequestId, member.companyMemberId(), request));
    }

    /** 멈춘 것처럼 보이는 실행을 다시 이어 실행한다 (사람이 할 일이 남은 상태면 아무것도 하지 않는다) */
    @PostMapping("/continue")
    public ResponseEntity<OrchestrationView> continueRun(@PathVariable UUID projectId,
            @PathVariable UUID changeRequestId, CurrentMember member) {
        return ResponseEntity.ok(orchestrationBridgeService.continueRun(projectId, changeRequestId, member.companyMemberId()));
    }

    @PostMapping("/resume")
    public ResponseEntity<OrchestrationView> resume(@PathVariable UUID projectId,
            @PathVariable UUID changeRequestId, CurrentMember member,
            @jakarta.validation.Valid @RequestBody com.weave.run.dto.orchestration.OrchestrationDtos.ResumeRequest request) {
        return ResponseEntity.ok(orchestrationBridgeService.resume(projectId, changeRequestId, member.companyMemberId(), request));
    }
}
