package com.weave.common.controller;

import com.weave.common.dto.GoogleLoginResponse;
import com.weave.common.dto.InvitationResponse;
import com.weave.common.dto.WorkspaceCreateRequest;
import com.weave.common.service.OnboardingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * 온보딩 — Google 로그인(JWT) 후 워크스페이스 생성 / 초대 확인·수락.
 * 응답은 로그인 응답의 companies 항목과 같은 형식이라, 프론트는 받은 companyId를 X-Company-Id로 바로 쓰면 된다.
 */
@RestController
@RequestMapping("/api/v1")
public class OnboardingController {

    private final OnboardingService onboardingService;

    public OnboardingController(OnboardingService onboardingService) {
        this.onboardingService = onboardingService;
    }

    /** 새 워크스페이스 생성 (만든 사람 = OWNER) */
    @PostMapping("/companies")
    public ResponseEntity<GoogleLoginResponse.CompanyMembershipInfo> createWorkspace(
            @Valid @RequestBody WorkspaceCreateRequest request, @AuthenticationPrincipal Jwt jwt) {
        GoogleLoginResponse.CompanyMembershipInfo created = onboardingService.createWorkspace(userId(jwt), request);
        return ResponseEntity.created(URI.create("/api/v1/companies/" + created.companyId())).body(created);
    }

    /** 내 이메일로 온 초대 목록 */
    @GetMapping("/users/me/invitations")
    public List<InvitationResponse> myInvitations(@AuthenticationPrincipal Jwt jwt) {
        return onboardingService.listMyInvitations(userId(jwt));
    }

    /** 초대 수락 (계정 연결 + ACTIVE) */
    @PostMapping("/users/me/invitations/{companyMemberId}/accept")
    public GoogleLoginResponse.CompanyMembershipInfo acceptInvitation(@PathVariable UUID companyMemberId,
                                                                      @AuthenticationPrincipal Jwt jwt) {
        return onboardingService.acceptInvitation(userId(jwt), companyMemberId);
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
