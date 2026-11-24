package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.service.RequestItemService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

/** CR-14. 로그인 요청자 전달은 기존 B 계약을 사용한다. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/review-versions/{reviewVersionId}/items")
@RequiredArgsConstructor
public class RequestItemController {
    private final RequestItemService requestItemService;

    @PutMapping
    public ResponseEntity<ReviewDetailResponse> save(
            @PathVariable("projectId") UUID projectId,
            @PathVariable("changeRequestId") UUID changeRequestId,
            @PathVariable("reviewVersionId") UUID reviewVersionId,
            @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actorMemberId,
            @RequestBody SaveRequestItemsRequest request
    ) {
        return ResponseEntity.ok(requestItemService.save(
                projectId, changeRequestId, reviewVersionId, actorMemberId, request
        ));
    }
}
