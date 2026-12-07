package com.weave.common.controller;

import com.weave.common.dto.*;
import com.weave.common.service.AccountDepartureService;
import com.weave.global.exception.*;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AccountDepartureController {
    private final AccountDepartureService service;
    private final boolean cookieSecure;
    public AccountDepartureController(AccountDepartureService service,@Value("${app.security.refresh-cookie.secure:false}")boolean cookieSecure) {
        this.service=service;this.cookieSecure=cookieSecure;
    }
    @GetMapping("/users/me/departure-options") public AccountDepartureOptions options(@AuthenticationPrincipal Jwt jwt) {return service.options(userId(jwt));}
    @PostMapping("/companies/{companyId}/leave") public ResponseEntity<Void> leave(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID companyId,@Valid @RequestBody AccountDepartureRequest request) {
        service.leaveCompany(userId(jwt),companyId,request);return ResponseEntity.noContent().build();
    }
    @PostMapping("/companies/{companyId}/ownership-transfer") public ResponseEntity<Void> transfer(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID companyId,@Valid @RequestBody OwnershipTransferRequest request) {
        service.transferOwnership(userId(jwt),companyId,request);return ResponseEntity.noContent().build();
    }
    @PostMapping("/users/me/withdraw") public ResponseEntity<Void> withdraw(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody AccountDepartureRequest request) {
        service.withdraw(userId(jwt),request);
        var cookie=ResponseCookie.from("weave_refresh","").httpOnly(true).secure(cookieSecure).sameSite("Lax").path("/api/v1/auth").maxAge(Duration.ZERO).build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,cookie.toString()).build();
    }
    private UUID userId(Jwt jwt) {
        if(jwt==null)throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        try{return UUID.fromString(jwt.getSubject());}catch(IllegalArgumentException e){throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);}
    }
}
