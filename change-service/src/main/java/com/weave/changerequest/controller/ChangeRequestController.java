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
 * JWT 요청자는 B 인증 인터셉터에서 결정하고, 업무 권한은 서비스에서 검사한다.
 */
@RestController
@RequestMapping("/api/v1")
public class ChangeRequestController {

    private final ChangeRequestService changeRequestService;
    private final String initialProgressStatus;

    public ChangeRequestController(
            ChangeRequestService changeRequestService,
            @Value("${weave.changerequest.initial-progress-status:RECEIVED}")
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