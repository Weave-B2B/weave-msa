package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.ProjectMarginDtos.Basis;
import com.weave.project.dto.ProjectMarginDtos.Preview;
import com.weave.project.dto.ProjectMarginDtos.SaveBasis;
import com.weave.project.service.ProjectMarginService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
public class ProjectMarginController {
    private final ProjectMarginService service;

    @GetMapping("/margin-basis")
    public ResponseEntity<Preview> budget(@PathVariable UUID projectId, CurrentMember member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.budget(projectId, member));
    }

    @PostMapping("/margin-basis")
    public ResponseEntity<Basis> saveBasis(@PathVariable UUID projectId, CurrentMember member,
                                           @Valid @RequestBody SaveBasis request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.saveBasis(projectId, member, request));
    }

    @GetMapping("/change-requests/{requestId}/margin-preview")
    public ResponseEntity<Preview> preview(@PathVariable UUID projectId, @PathVariable UUID requestId,
            CurrentMember member, @RequestParam(required = false) String estimateInputHash,
            @RequestParam(defaultValue = "false") boolean confirmNetChange) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.preview(projectId, requestId, member, estimateInputHash, confirmNetChange));
    }
}
