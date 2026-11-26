package com.weave.changerequest.controller;

import com.weave.changerequest.dto.AddRequestSourceRequest;
import com.weave.changerequest.dto.AddRequestSourceResponse;
import com.weave.changerequest.service.RequestSourceService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * CR-08: 추가 원문·자료 등록.
 *
 * A/G 검증 연동 완료 전에는 외부에 제공하지 않는다.
 */
@RestController
@RequestMapping(
        "/api/v1/projects/{projectId}/change-requests/{changeRequestId}/sources"
)
@RequiredArgsConstructor
public class RequestSourceController {

    private final RequestSourceService requestSourceService;

    @PostMapping
    public ResponseEntity<AddRequestSourceResponse> add(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @Valid @RequestBody AddRequestSourceRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        AddRequestSourceResponse response = requestSourceService.add(
                projectId,
                changeRequestId,
                actorMemberId,
                request
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}