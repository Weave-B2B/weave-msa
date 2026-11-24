package com.weave.scope.controller;

import com.weave.global.auth.CurrentMember;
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
 * 요청자는 G CurrentMember로 받는다 (운영: 로그인 JWT + X-Company-Id, local: X-Dev-* 헤더). 없으면 401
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

            CurrentMember member
    ) {
        return ResponseEntity.ok(evidenceService.findDetail(projectId, evidenceId, member.companyMemberId()));
    }

    // C-07 근거 수동 추가
    @PostMapping("/request-items/{requestItemId}/evidences")
    public ResponseEntity<EvidenceResponse> create(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("requestItemId") UUID requestItemId,

            CurrentMember member,

            @Valid @RequestBody CreateEvidenceRequest request
    ) {
        EvidenceResponse response = evidenceService.create(
                projectId,
                requestItemId,
                member.companyMemberId(),
                request
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    // C-08 근거 제외
    @PatchMapping("/evidences/{evidenceId}/exclusion")
    public ResponseEntity<EvidenceExclusionResponse> exclude(
            @PathVariable("projectId") UUID projectId,

            @PathVariable("evidenceId") UUID evidenceId,

            CurrentMember member,

            @Valid @RequestBody ExcludeEvidenceRequest request
    ) {
        EvidenceExclusionResponse response = evidenceService.exclude(
                projectId,
                evidenceId,
                member.companyMemberId(),
                request
        );

        return ResponseEntity.ok(response);
    }
}
