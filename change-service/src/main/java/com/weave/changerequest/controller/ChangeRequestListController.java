package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.dto.ChangeRequestListResponse;
import com.weave.changerequest.dto.WorkspaceChangeRequestListQuery;
import com.weave.changerequest.dto.WorkspaceChangeRequestListResponse;
import com.weave.changerequest.service.ChangeRequestListService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * CR-02: 변경 요청 목록 조회 (프로젝트별, 워크스페이스 전체 #124).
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

    /** #124: 사이드바 "변경 요청" 통합 수신함. 참여 중인 프로젝트의 요청 전체 */
    @GetMapping("/change-requests")
    public ResponseEntity<WorkspaceChangeRequestListResponse> getWorkspaceList(
            @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actorMemberId,
            @ModelAttribute WorkspaceChangeRequestListQuery query
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        return ResponseEntity.ok(changeRequestListService.getWorkspaceList(actorMemberId, query));
    }
}
