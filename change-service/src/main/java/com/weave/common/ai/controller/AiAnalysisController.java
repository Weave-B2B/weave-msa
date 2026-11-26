package com.weave.common.ai.controller;

import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.service.AiAnalysisService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * G. AI 분석 API — G-17 상태·결과 조회, G-12 재시도, G-13 실패 작업 목록
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AiAnalysisController {

    private final AiAnalysisService aiAnalysisService;

    /** G-17: AI 분석의 상태·결과·오류 코드·재시도 가능 여부를 조회한다. */
    @GetMapping("/ai-analyses/{aiAnalysisId}")
    public AiAnalysisView get(@PathVariable UUID aiAnalysisId) {
        return aiAnalysisService.get(aiAnalysisId);
    }
}
