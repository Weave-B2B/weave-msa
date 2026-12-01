package com.weave.common.ai.controller;

import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.service.AiAnalysisQueryService;
import com.weave.global.auth.CurrentMember;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * G. AI 분석 API — G-17 상태·결과 조회, G-12 재시도, G-13 실패 작업 목록
 * G-17은 로그인 사용자가 해당 분석 대상 프로젝트를 볼 수 있을 때만 노출한다(인가 없이 결과·입력을 공개하지 않음).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AiAnalysisController {

    private final AiAnalysisQueryService aiAnalysisQueryService;

    /** G-17: AI 분석의 상태·결과·오류 코드·재시도 가능 여부를 조회한다. */
    @GetMapping("/ai-analyses/{aiAnalysisId}")
    public AiAnalysisView get(@PathVariable UUID aiAnalysisId, CurrentMember member) {
        return aiAnalysisQueryService.getAnalysisForCompanyMember(aiAnalysisId, member.companyMemberId());
    }

    /** G-12: 재시도 가능한 FAILED 분석을 다시 QUEUED 처리하고 AI 서버로 재발행한다. */
    @PostMapping("/ai-analyses/{aiAnalysisId}/retry")
    public AiJobView retry(@PathVariable UUID aiAnalysisId, CurrentMember member) {
        return aiAnalysisQueryService.retryAnalysis(aiAnalysisId, member.companyMemberId());
    }
}
