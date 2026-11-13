package com.weave.project.controller;

import com.weave.project.dto.InternalBaselineChunksResponse;
import com.weave.project.service.InternalBaselineQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * AI Server 전용 내부 API — Agent2가 기준선 문서와 AI 색인 청크 원문을 읽는다.
 * 서비스 토큰(X-Internal-Token)으로 인증한다(/internal/** 인터셉터).
 */
@RestController
@RequestMapping("/internal/v1/baselines")
@RequiredArgsConstructor
public class InternalBaselineController {

    private final InternalBaselineQueryService queryService;

    @GetMapping("/{baselineId}/chunks")
    public InternalBaselineChunksResponse chunks(@PathVariable UUID baselineId) {
        return queryService.getChunks(baselineId);
    }
}
