package com.weave.mail.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.dto.AuthorizeUrlResponse;
import com.weave.mail.dto.MailConnectionView;
import com.weave.mail.service.MailConnectionService;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Gmail 연결 (#111). 로그인한 구성원 본인의 Gmail을 연결·조회·해제한다.
 * 콜백은 Google이 브라우저를 돌려보내는 주소라 로그인 토큰이 없다 → 서명된 state로 구성원을 확인한다.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/mail/gmail")
@RequiredArgsConstructor
public class GmailConnectionController {

    private final MailConnectionService connectionService;
    private final GmailProperties properties;

    /** 연결 시작: Google 동의 화면 주소 */
    @GetMapping("/authorize-url")
    public ResponseEntity<AuthorizeUrlResponse> authorizeUrl(CurrentMember member) {
        return ResponseEntity.ok(connectionService.authorizeUrl(member.companyMemberId()));
    }

    /** 초안 작성 기능에 필요한 권한만 별도로 요청한다. */
    @GetMapping("/compose/authorize-url")
    public ResponseEntity<AuthorizeUrlResponse> authorizeComposeUrl(CurrentMember member) {
        return ResponseEntity.ok(connectionService.authorizeComposeUrl(member.companyMemberId()));
    }

    /** Google OAuth 콜백 → 처리 후 프론트 화면으로 돌려보낸다 */
    @GetMapping("/callback")
    public ResponseEntity<?> callback(@RequestParam(value = "code", required = false) String code,
                                      @RequestParam(value = "state", required = false) String state,
                                      @RequestParam(value = "error", required = false) String error) {
        String status = "connected";
        String reason = null;
        if (StringUtils.hasText(error)) {
            status = "error";
            reason = "GOOGLE_" + error.replaceAll("[^A-Za-z0-9_]", "");   // 사용자가 동의를 거절한 경우 (access_denied)
        } else {
            try {
                connectionService.completeConnection(code, state);
            } catch (BusinessException e) {
                log.warn("[Gmail] 연결 실패: {}", e.getErrorCode().getCode());
                status = "error";
                reason = e.getErrorCode().getCode();
            }
        }
        if (!StringUtils.hasText(properties.frontendRedirectUrl())) {
            java.util.Map<String, String> body = new java.util.LinkedHashMap<>();
            body.put("gmail", status);
            if (reason != null) {
                body.put("reason", reason);
            }
            return ResponseEntity.ok(body);
        }
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(properties.frontendRedirectUrl())
                .queryParam("gmail", status);
        if (reason != null) {
            target.queryParam("reason", reason);
        }
        URI location = target.encode().build().toUri();
        return ResponseEntity.status(HttpStatus.FOUND).location(location).build();
    }

    /** 내 연결 상태. 연결한 적이 없으면 204 */
    @GetMapping("/connection")
    public ResponseEntity<MailConnectionView> connection(CurrentMember member) {
        return connectionService.getConnection(member.companyMemberId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** 연결 해제 */
    @DeleteMapping("/connection")
    public ResponseEntity<Void> disconnect(CurrentMember member) {
        connectionService.disconnect(member.companyMemberId());
        return ResponseEntity.noContent().build();
    }
}
