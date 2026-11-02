package com.weave.scope.controller;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.dto.CreateEvidenceRequest;
import com.weave.scope.dto.EvidenceDetailResponse;
import com.weave.scope.dto.EvidenceExclusionResponse;
import com.weave.scope.dto.EvidenceResponse;
import com.weave.scope.dto.ExcludeEvidenceRequest;
import com.weave.scope.service.EvidenceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * 근거 (item_evidence) — C-05, C-07, C-08
 *
 * G의 회사·프로젝트 접근 권한 검증 완료 전에는 외부에 제공하지 않는다.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class EvidenceController {

    private final EvidenceService evidenceService;

    // C-05 근거 인용 상세 조회
    @GetMapping("/evidences/{evidenceId}")
    public ResponseEntity<EvidenceDetailResponse> findDetail(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("evidenceId") UUID evidenceId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId
    ) {
        requireActor(actorMemberId);

        return ResponseEntity.ok(evidenceService.findDetail(projectId, evidenceId, actorMemberId));
    }

    // C-07 근거 수동 추가
    @PostMapping("/request-items/{requestItemId}/evidences")
    public ResponseEntity<EvidenceResponse> create(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("requestItemId") UUID requestItemId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @Valid @RequestBody CreateEvidenceRequest request
    ) {
        requireActor(actorMemberId);

        EvidenceResponse response = evidenceService.create(
                projectId,
                requestItemId,
                actorMemberId,
                request
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // C-08 근거 제외
    @PatchMapping("/evidences/{evidenceId}/exclusion")
    public ResponseEntity<EvidenceExclusionResponse> exclude(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("evidenceId") UUID evidenceId,

            @RequestAttribute(
                    value = "authenticatedCompanyMemberId",
                    required = false
            )
            UUID actorMemberId,

            @Valid @RequestBody ExcludeEvidenceRequest request
    ) {
        requireActor(actorMemberId);

        EvidenceExclusionResponse response = evidenceService.exclude(
                projectId,
                evidenceId,
                actorMemberId,
                request
        );

        return ResponseEntity.ok(response);
    }

    private void requireActor(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
    }
}
