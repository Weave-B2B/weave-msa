package com.weave.project.controller;

import com.weave.project.dto.DocumentReviewDtos.InternalReviewSource;
import com.weave.project.service.DocumentReviewService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** AI Server 전용 — 문서 검토 워커가 대상 문서·청크와 관련 기존 AI 판단을 읽는다 (X-Internal-Token) */
@RestController
@RequestMapping("/internal/v1/document-reviews")
@RequiredArgsConstructor
public class InternalDocumentReviewController {

    private final DocumentReviewService service;

    @GetMapping("/{reviewId}/source")
    public InternalReviewSource source(@PathVariable UUID reviewId) {
        return service.source(reviewId);
    }
}
