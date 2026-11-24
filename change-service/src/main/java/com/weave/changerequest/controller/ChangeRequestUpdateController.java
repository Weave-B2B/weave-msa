package com.weave.changerequest.controller;

import com.weave.changerequest.dto.UpdateChangeRequestRequest;
import com.weave.changerequest.service.ChangeRequestUpdateService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * CR-05: 변경 요청 기본 정보 수정.
 *
 * G의 수정 권한·담당자 검증·감사 기록을 서비스에서 처리한다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ChangeRequestUpdateController {

    private final ChangeRequestUpdateService changeRequestUpdateService;

    @PatchMapping("/projects/{projectId}/change-requests/{changeRequestId}")
    public ResponseEntity<Void> update(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @Valid @RequestBody UpdateChangeRequestRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        changeRequestUpdateService.update(
                projectId,
                changeRequestId,
                actorMemberId,
                request
        );

        return ResponseEntity.noContent().build();
    }
}