package com.weave.changerequest.controller;

import com.weave.changerequest.dto.CreateRequestNoteRequest;
import com.weave.changerequest.dto.RequestNoteListResponse;
import com.weave.changerequest.dto.RequestNoteResponse;
import com.weave.changerequest.service.RequestNoteService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * G의 회사·프로젝트 접근 권한 검증 완료 전에는 외부에 제공하지 않는다.
 */
@RestController
@RequestMapping(
        "/api/v1/projects/{projectId}/change-requests/{changeRequestId}/notes"
)
@RequiredArgsConstructor
public class RequestNoteController {

    private final RequestNoteService requestNoteService;

    @PostMapping
    public ResponseEntity<RequestNoteResponse> create(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @Valid @RequestBody CreateRequestNoteRequest request
    ) {
        requireActor(actorMemberId);

        RequestNoteResponse response = requestNoteService.create(
                projectId,
                changeRequestId,
                actorMemberId,
                request
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<RequestNoteListResponse> getList(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("changeRequestId") UUID changeRequestId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @RequestParam(value = "page", defaultValue = "0") int page,

            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.ok(
                requestNoteService.getList(
                        projectId,
                        changeRequestId,
                        page,
                        size
                )
        );
    }

    private void requireActor(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
    }
}