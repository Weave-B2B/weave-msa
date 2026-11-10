package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ChangeRequestDetailResponse;
import com.weave.changerequest.service.ChangeRequestQueryService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * CR-04: 변경 요청 상세 조회.
 *
 * 서비스에서 G의 프로젝트 조회 권한을 확인한다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ChangeRequestDetailController {

    private final ChangeRequestQueryService changeRequestQueryService;

    @GetMapping("/projects/{projectId}/change-requests/{changeRequestId}")
    public ResponseEntity<ChangeRequestDetailResponse> getDetail(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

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
                changeRequestQueryService.getDetail(projectId, changeRequestId, actorMemberId)
        );
    }
}