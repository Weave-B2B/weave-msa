package com.weave.common.controller;
import com.weave.common.dto.PasswordChangeRequest;
import com.weave.common.dto.PasswordSettingsResponse;
import com.weave.common.service.PasswordChangeService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
/** Account operation: company membership/verification is intentionally not required. */
@RestController @RequestMapping("/api/v1/users/me/password")
public class PasswordChangeController {
 private final PasswordChangeService service;
 private final boolean cookieSecure;
 public PasswordChangeController(PasswordChangeService service,
   @Value("${app.security.refresh-cookie.secure:false}") boolean cookieSecure) {
  this.service=service;this.cookieSecure=cookieSecure;
 }
 @GetMapping public PasswordSettingsResponse settings(@AuthenticationPrincipal Jwt jwt) { return service.settings(userId(jwt)); }
 @PostMapping public ResponseEntity<Void> change(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody PasswordChangeRequest request) {
  service.change(userId(jwt),request);
  var cookie=ResponseCookie.from("weave_refresh", "").httpOnly(true).secure(cookieSecure)
    .sameSite("Lax").path("/api/v1/auth").maxAge(Duration.ZERO).build();
  return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,cookie.toString()).build();
 }
 private UUID userId(Jwt jwt) {
  if(jwt==null) throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
  try { return UUID.fromString(jwt.getSubject()); }
  catch(IllegalArgumentException ex) { throw new BusinessException(GlobalErrorCode.UNAUTHORIZED); }
 }
}
