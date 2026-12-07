package com.weave.common.controller;

import com.weave.common.dto.AccessTokenResponse;
import com.weave.common.dto.AuditEventResponse;
import com.weave.common.dto.CompanyMemberCreateRequest;
import com.weave.common.dto.CompanyMemberResponse;
import com.weave.common.dto.CompanyMemberUpdateRequest;
import com.weave.common.dto.GoogleLoginRequest;
import com.weave.common.dto.GoogleLoginResponse;
import com.weave.common.dto.MyProfileResponse;
import com.weave.common.dto.ProjectMemberCreateRequest;
import com.weave.common.dto.ProjectMemberResponse;
import com.weave.common.dto.PasswordLoginRequest;
import com.weave.common.dto.PasswordRegistrationRequest;
import com.weave.common.dto.RolePermissionsResponse;
import com.weave.common.service.AuditHistoryService;
import com.weave.common.service.AuthService;
import com.weave.common.service.AuthSessionService;
import com.weave.common.service.CompanyMemberService;
import com.weave.common.service.CurrentUserService;
import com.weave.common.service.ProjectMembershipService;
import com.weave.common.service.RolePermissionService;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** G파트 API 진입점. */
@RestController
@RequestMapping("/api/v1")
public class CommonController {
    private static final String REFRESH_COOKIE = "weave_refresh";

    private final AuthService authService;
    private final AuthSessionService authSessionService;
    private final CompanyMemberService companyMemberService;
    private final RolePermissionService rolePermissionService;
    private final CurrentUserService currentUserService;
    private final ProjectMembershipService projectMembershipService;
    private final AuditHistoryService auditHistoryService;
    private final boolean refreshCookieSecure;

    public CommonController(AuthService authService,
                            AuthSessionService authSessionService,
                            CompanyMemberService companyMemberService,
                            RolePermissionService rolePermissionService,
                            CurrentUserService currentUserService,
                            ProjectMembershipService projectMembershipService,
                            AuditHistoryService auditHistoryService,
                            @Value("${app.security.refresh-cookie.secure:false}") boolean refreshCookieSecure) {
        this.authService = authService;
        this.authSessionService = authSessionService;
        this.companyMemberService = companyMemberService;
        this.rolePermissionService = rolePermissionService;
        this.currentUserService = currentUserService;
        this.projectMembershipService = projectMembershipService;
        this.auditHistoryService = auditHistoryService;
        this.refreshCookieSecure = refreshCookieSecure;
    }

    /** G-04: Google ID Token을 검증하고 Weave access token을 발급한다. Refresh token은 HttpOnly cookie로 보낸다. */
    @PostMapping("/auth/google")
    public ResponseEntity<GoogleLoginResponse> loginWithGoogle(@Valid @RequestBody GoogleLoginRequest request) {
        AuthService.LoginResult result = authService.loginWithGoogle(request.idToken());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE,
                        refreshCookie(result.refreshToken(), result.refreshTokenExpiresInSeconds()).toString())
                .body(result.response());
    }

    /** G-04 확장: 이메일/비밀번호 가입 후 동일한 Weave 세션을 발급한다. */
    @PostMapping("/auth/register")
    public ResponseEntity<GoogleLoginResponse> registerWithPassword(
            @Valid @RequestBody PasswordRegistrationRequest request) {
        AuthService.LoginResult result = authService.registerWithPassword(request.name(), request.email(), request.password(),
                request.verificationToken());
        return ResponseEntity.status(201)
                .header(HttpHeaders.SET_COOKIE,
                        refreshCookie(result.refreshToken(), result.refreshTokenExpiresInSeconds()).toString())
                .body(result.response());
    }

    /** G-04 확장: 이메일/비밀번호를 검증하고 동일한 Weave 세션을 발급한다. */
    @PostMapping("/auth/login")
    public ResponseEntity<GoogleLoginResponse> loginWithPassword(
            @Valid @RequestBody PasswordLoginRequest request) {
        AuthService.LoginResult result = authService.loginWithPassword(request.email(), request.password());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE,
                        refreshCookie(result.refreshToken(), result.refreshTokenExpiresInSeconds()).toString())
                .body(result.response());
    }

    /** G-05: HttpOnly refresh cookie를 회전시키고 새 access token을 발급한다. */
    @PostMapping("/auth/refresh")
    public ResponseEntity<AccessTokenResponse> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        AuthSessionService.RefreshResult result = authSessionService.rotate(refreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE,
                        refreshCookie(result.refreshToken(), result.refreshTokenExpiresInSeconds()).toString())
                .body(new AccessTokenResponse(result.accessToken(), "Bearer", result.accessTokenExpiresInSeconds()));
    }

    /** G-06: refresh session을 폐기하고 브라우저 쿠키를 만료시킨다. */
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        authSessionService.revoke(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, expiredRefreshCookie().toString())
                .build();
    }

    /** G-07: 로그인한 사용자의 프로필과 회사·프로젝트별 소속/역할 조회. */
    @GetMapping("/users/me")
    public MyProfileResponse myProfile(@AuthenticationPrincipal Jwt jwt) {
        return currentUserService.getMyProfile(userId(jwt));
    }

    /** G-18: 회사 구성원 목록. role 필터는 선택 사항. */
    @GetMapping("/companies/{companyId}/members")
    public List<CompanyMemberResponse> companyMembers(@PathVariable UUID companyId,
                                                       @RequestParam(required = false) String role,
                                                       @AuthenticationPrincipal Jwt jwt) {
        return companyMemberService.list(companyId, userId(jwt), role);
    }

    /** G-19: 회사 구성원 초대 생성 및 안내 메일 발송. 발송 실패 시 초대도 롤백한다. */
    @PostMapping("/companies/{companyId}/members")
    public ResponseEntity<CompanyMemberResponse> inviteCompanyMember(@PathVariable UUID companyId,
                                                                      @Valid @RequestBody CompanyMemberCreateRequest request,
                                                                      @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201).body(companyMemberService.invite(companyId, userId(jwt), request));
    }

    /** G-20: 회사 구성원의 역할·승인 권한·상태 변경. */
    @PatchMapping("/companies/{companyId}/members/{companyMemberId}")
    public CompanyMemberResponse updateCompanyMember(@PathVariable UUID companyId,
                                                      @PathVariable UUID companyMemberId,
                                                      @Valid @RequestBody CompanyMemberUpdateRequest request,
                                                      @AuthenticationPrincipal Jwt jwt) {
        return companyMemberService.update(companyId, companyMemberId, userId(jwt), request);
    }

    /** G-21: 역할별 행동 권한 조회. 역할별 권한 매핑은 현재 초기 정책이며 팀 확정 후 조정해야 한다. */
    @GetMapping("/roles/{role}/permissions")
    public RolePermissionsResponse rolePermissions(@PathVariable String role) {
        return rolePermissionService.getPermissions(role);
    }

    /** G-08: 특정 프로젝트의 활성 구성원 목록 조회. role 필터는 선택 사항. */
    @GetMapping("/projects/{projectId}/members")
    public List<ProjectMemberResponse> projectMembers(@PathVariable UUID projectId,
                                                      @RequestParam(required = false) String role,
                                                      @AuthenticationPrincipal Jwt jwt) {
        return projectMembershipService.list(projectId, userId(jwt), role);
    }

    /** G-09: 같은 회사의 활성 company_member를 프로젝트에 추가한다. */
    @PostMapping("/projects/{projectId}/members")
    public ResponseEntity<ProjectMemberResponse> addProjectMember(@PathVariable UUID projectId,
                                                                   @Valid @RequestBody ProjectMemberCreateRequest request,
                                                                   @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(201)
                .body(projectMembershipService.add(projectId, userId(jwt), request));
    }

    /** G-10: 프로젝트 구성원을 soft-delete 처리한다. */
    @DeleteMapping("/projects/{projectId}/members/{projectMemberId}")
    public ResponseEntity<Void> removeProjectMember(@PathVariable UUID projectId,
                                                     @PathVariable UUID projectMemberId,
                                                     @AuthenticationPrincipal Jwt jwt) {
        projectMembershipService.remove(projectId, projectMemberId, userId(jwt));
        return ResponseEntity.noContent().build();
    }

    /** G-01: 회사 감사 이력 조회. page는 0부터 시작하며 size는 1~100이다. */
    @GetMapping("/companies/{companyId}/audit-events")
    public Page<AuditEventResponse> auditHistory(@PathVariable UUID companyId,
                                                 @RequestParam(required = false) UUID projectId,
                                                 @RequestParam(required = false) UUID actorUserId,
                                                 @RequestParam(required = false) String action,
                                                 @RequestParam(required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                                 @RequestParam(required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 @AuthenticationPrincipal Jwt jwt) {
        return auditHistoryService.listCompanyHistory(companyId, userId(jwt), projectId, actorUserId,
                action, from, to, page, size);
    }

    /** G-02: 특정 대상 ID의 변경 이력 조회. targetType 예: COMPANY_MEMBER, PROJECT_MEMBER. */
    @GetMapping("/companies/{companyId}/audit-events/targets/{targetType}/{targetId}")
    public Page<AuditEventResponse> targetHistory(@PathVariable UUID companyId,
                                                  @PathVariable String targetType,
                                                  @PathVariable UUID targetId,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size,
                                                  @AuthenticationPrincipal Jwt jwt) {
        return auditHistoryService.listTargetHistory(companyId, userId(jwt), targetType, targetId, page, size);
    }

    private ResponseCookie refreshCookie(String value, long maxAgeSeconds) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(refreshCookieSecure)
                .sameSite("Lax")
                .path("/api/v1/auth")
                .maxAge(Duration.ofSeconds(maxAgeSeconds))
                .build();
    }

    private ResponseCookie expiredRefreshCookie() {
        return ResponseCookie.from(REFRESH_COOKIE, "")
                .httpOnly(true)
                .secure(refreshCookieSecure)
                .sameSite("Lax")
                .path("/api/v1/auth")
                .maxAge(Duration.ZERO)
                .build();
    }

    private UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
