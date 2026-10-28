package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.service.ReviewQueryService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * CR-10: 검토 상세 조회.
 *
 * G의 회사·프로젝트 접근 권한 검증 완료 전에는 외부에 제공하지 않는다.
 */
@RestController
@RequestMapping(
        "/api/v1/projects/{projectId}/change-requests/{changeRequestId}/review-versions"
)
@RequiredArgsConstructor
public class ReviewDetailController {

    private final ReviewQueryService reviewQueryService;

    @GetMapping("/{reviewVersionId}")
    public ResponseEntity<ReviewDetailResponse> getDetail(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @PathVariable("reviewVersionId") UUID reviewVersionId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        return ResponseEntity.ok(
                reviewQueryService.getDetail(
                        projectId,
                        changeRequestId,
                        reviewVersionId
                )
        );
    }
}