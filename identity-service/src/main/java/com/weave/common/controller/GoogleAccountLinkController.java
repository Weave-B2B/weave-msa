package com.weave.common.controller;

import com.weave.common.dto.GoogleAccountLinkRequest;
import com.weave.common.dto.GoogleAccountLinkStatus;
import com.weave.common.service.GoogleAccountLinkService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth/google/link")
public class GoogleAccountLinkController {
    private final GoogleAccountLinkService service;
    public GoogleAccountLinkController(GoogleAccountLinkService service) { this.service = service; }
    @GetMapping public GoogleAccountLinkStatus status(@AuthenticationPrincipal Jwt jwt) { return service.status(userId(jwt)); }
    @PostMapping public ResponseEntity<Void> link(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody GoogleAccountLinkRequest request) {
        service.link(userId(jwt), request);
        return ResponseEntity.noContent().build();
    }
    private UUID userId(Jwt jwt) {
        if (jwt == null) throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        try { return UUID.fromString(jwt.getSubject()); }
        catch (IllegalArgumentException e) { throw new BusinessException(GlobalErrorCode.UNAUTHORIZED); }
    }
}
