package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.DocumentReviewDtos.CreateRequest;
import com.weave.project.dto.DocumentReviewDtos.FindingHandleRequest;
import com.weave.project.dto.DocumentReviewDtos.FindingResponse;
import com.weave.project.dto.DocumentReviewDtos.JudgmentRefsResponse;
import com.weave.project.dto.DocumentReviewDtos.ReviewResponse;
import com.weave.project.dto.DocumentReviewDtos.ReviewSummary;
import com.weave.project.service.DocumentReviewService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 문서 검토 (#127, 정책 5·6) — 문서 버전 비교 + AI 다중 문서 검토. 결과는 후보이며 기준선·판단을 바꾸지 않는다 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class DocumentReviewController {

    private final DocumentReviewService service;

    @PostMapping("/document-reviews")
    public ReviewResponse request(@PathVariable UUID projectId, CurrentMember member, @Valid @RequestBody CreateRequest req) {
        return service.request(projectId, member, req);
    }

    @GetMapping("/document-reviews")
    public List<ReviewSummary> list(@PathVariable UUID projectId, CurrentMember member) {
        return service.list(projectId, member);
    }

    @GetMapping("/document-reviews/{reviewId}")
    public ReviewResponse get(@PathVariable UUID projectId, @PathVariable UUID reviewId, CurrentMember member) {
        return service.get(projectId, reviewId, member);
    }

    @PatchMapping("/document-reviews/{reviewId}/findings/{findingId}")
    public FindingResponse handleFinding(@PathVariable UUID projectId, @PathVariable UUID reviewId,
                                         @PathVariable UUID findingId, CurrentMember member,
                                         @Valid @RequestBody FindingHandleRequest req) {
        return service.handleFinding(projectId, reviewId, findingId, member, req);
    }

    /** 이 문서 버전을 근거로 쓴 기존 AI 판정 (관련 AI 판단) */
    @GetMapping("/document-versions/{documentVersionId}/ai-judgments")
    public JudgmentRefsResponse judgmentRefs(@PathVariable UUID projectId, @PathVariable UUID documentVersionId,
                                             CurrentMember member) {
        return service.judgmentRefs(projectId, documentVersionId, member);
    }
}
