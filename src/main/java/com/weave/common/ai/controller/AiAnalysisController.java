package com.weave.common.ai.controller;

import com.weave.common.ai.service.AiAnalysisService;
import lombok.RequiredArgsConstructor;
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
}
