package com.weave.changerequest.controller;

import com.weave.changerequest.dto.CreateReviewVersionRequest;
import com.weave.changerequest.dto.CreateReviewVersionResponse;
import com.weave.changerequest.service.ReviewVersionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

/** 요청자 전달은 기존 B 인증 계약을 사용한다. JWT 연결·행동별 권한·감사 기록은 추후 연동한다. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/review-versions")
@RequiredArgsConstructor
public class ReviewVersionController {

    private final ReviewVersionService reviewVersionService;

    @PostMapping
    public ResponseEntity<CreateReviewVersionResponse> create(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @RequestAttribute(value = "authenticatedCompanyMemberId", required = false)
            UUID actorMemberId,
            @RequestBody CreateReviewVersionRequest request
    ) {
        var response = reviewVersionService.create(
                projectId, changeRequestId, actorMemberId, request
        );
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{reviewVersionId}")
                .buildAndExpand(response.reviewVersionId())
                .toUri();
        return ResponseEntity.created(location).body(response);
    }
}
