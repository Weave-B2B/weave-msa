package com.weave.changerequest.controller;

import com.weave.changerequest.dto.CreateChangeRequestRequest;
import com.weave.changerequest.dto.CreateChangeRequestResponse;
import com.weave.changerequest.service.ChangeRequestService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

/**
 * CR-01: 변경 요청 등록.
 *
 * A/G 연동 및 프로젝트 권한 검증 완료 전에는 외부에 제공하지 않는다.
 */
@RestController
@RequestMapping("/api/v1")
public class ChangeRequestController {

    private final ChangeRequestService changeRequestService;
    private final String initialProgressStatus;

    public ChangeRequestController(
            ChangeRequestService changeRequestService,
            @Value("${weave.changerequest.initial-progress-status:}")
            String initialProgressStatus
    ) {
        this.changeRequestService = changeRequestService;
        this.initialProgressStatus = initialProgressStatus;
    }

    @PostMapping("/projects/{projectId}/change-requests")
    public ResponseEntity<CreateChangeRequestResponse> create(
            @PathVariable("projectId") UUID projectId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @Valid @RequestBody CreateChangeRequestRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        CreateChangeRequestResponse response = changeRequestService.create(
                projectId,
                actorMemberId,
                initialProgressStatus,
                request
        );

        URI location = URI.create(
                "/api/v1/projects/" + projectId
                        + "/change-requests/" + response.changeRequestId()
        );

        return ResponseEntity.created(location).body(response);
    }
}