package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.SaveReviewQuestionsRequest;
import com.weave.changerequest.service.ReviewQuestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

/** CR-15. 로그인 요청자는 기존 B 인증 계약을 사용한다. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/review-versions/{reviewVersionId}/questions")
@RequiredArgsConstructor
public class ReviewQuestionController {
    private final ReviewQuestionService reviewQuestionService;

    @PutMapping
    public ResponseEntity<ReviewDetailResponse> save(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @PathVariable("reviewVersionId") UUID reviewVersionId,
            @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actorMemberId,
            @RequestBody SaveReviewQuestionsRequest request
    ) {
        return ResponseEntity.ok(reviewQuestionService.save(
                projectId, changeRequestId, reviewVersionId, actorMemberId, request
        ));
    }
}
