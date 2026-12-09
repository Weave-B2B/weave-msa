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
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;
    private final com.weave.changerequest.service.ChangeRequestViewService viewService;

    public ChangeRequestController(
            ChangeRequestService changeRequestService,
            com.weave.changerequest.service.ChangeRequestViewService viewService,
            @Value("${weave.changerequest.initial-progress-status:RECEIVED}")
            String initialProgressStatus,
            org.springframework.context.ApplicationEventPublisher eventPublisher
    ) {
        this.changeRequestService = changeRequestService;
        this.initialProgressStatus = initialProgressStatus;
        this.eventPublisher = eventPublisher;
        this.viewService = viewService;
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

        // 직접 등록한 사람에게는 신규 알림을 띄우지 않는다 (메일 수집은 이 경로를 거치지 않는다)
        viewService.markCreated(response.changeRequestId(), actorMemberId);

        URI location = URI.create(
                "/api/v1/projects/" + projectId
                        + "/change-requests/" + response.changeRequestId()
        );
        // 등록이 끝난 뒤 AI 초안을 자동으로 만든다(별도 스레드). 메일 수집 요청은 Agent 1 분해 후 따로 시작한다
        eventPublisher.publishEvent(new com.weave.changerequest.dto.ChangeRequestCreatedEvent(
                projectId, response.changeRequestId(), actorMemberId));

        return ResponseEntity.created(location).body(response);
    }
}