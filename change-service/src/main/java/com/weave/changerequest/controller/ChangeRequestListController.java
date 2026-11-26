package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.dto.ChangeRequestListResponse;
import com.weave.changerequest.service.ChangeRequestListService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * CR-02: 변경 요청 목록 조회.
 *
 * 인증된 요청자 정보는 공통 인증 처리에서 제공해야 한다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ChangeRequestListController {

    private final ChangeRequestListService changeRequestListService;

    @GetMapping("/projects/{projectId}/change-requests")
    public ResponseEntity<ChangeRequestListResponse> getList(
            @PathVariable("projectId") UUID projectId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @ModelAttribute ChangeRequestListQuery query
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        return ResponseEntity.ok(
                changeRequestListService.getList(
                        projectId,
                        actorMemberId,
                        query
                )
        );
    }
}