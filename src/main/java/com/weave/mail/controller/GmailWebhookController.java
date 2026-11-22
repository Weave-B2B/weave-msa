package com.weave.mail.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.mail.client.PubSubTokenVerifier;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.MailSyncService;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gmail Pub/Sub push 수신 (#111). 알림에는 {emailAddress, historyId}만 있으므로 동기화를 비동기로 시작하고 바로 응답한다.
 * 2xx가 아니면 Pub/Sub이 재전송하므로, 처리할 수 없는 알림(모르는 계정 등)도 204로 끝낸다. 검증 실패만 403.
 */
@Slf4j
@RestController
public class GmailWebhookController {

    private final PubSubTokenVerifier tokenVerifier;
    private final MailConnectionRepository connectionRepository;
    private final MailSyncService syncService;
    private final GmailProperties properties;
    private final ObjectMapper objectMapper;
    private final Executor executor;

    public GmailWebhookController(PubSubTokenVerifier tokenVerifier, MailConnectionRepository connectionRepository,
                                  MailSyncService syncService, GmailProperties properties, ObjectMapper objectMapper,
                                  @Qualifier("mailTaskExecutor") Executor executor) {
        this.tokenVerifier = tokenVerifier;
        this.connectionRepository = connectionRepository;
        this.syncService = syncService;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.executor = executor;
    }

    // dev ingress는 /api 경로만 백엔드로 보내므로 /api 아래에 둔다
    @PostMapping("/api/v1/mail/gmail/webhook")
    public ResponseEntity<Void> receive(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
                                        @RequestBody(required = false) JsonNode body) {
        if (!properties.enabled() || !tokenVerifier.verify(auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        String email = emailOf(body);
        if (email == null) {
            return ResponseEntity.noContent().build();
        }
        connectionRepository.findByEmailAddress(MailConnection.normalize(email))
                .filter(MailConnection::isActive)
                .ifPresent(c -> executor.execute(() -> syncService.sync(c.getMailConnectionId())));
        return ResponseEntity.noContent().build();
    }

    private String emailOf(JsonNode body) {
        try {
            String data = body == null ? null : body.path("message").path("data").asText(null);
            if (data == null) {
                return null;
            }
            JsonNode decoded = objectMapper.readTree(new String(Base64.getDecoder().decode(data), StandardCharsets.UTF_8));
            return decoded.path("emailAddress").asText(null);
        } catch (Exception e) {
            log.warn("[Gmail] push 본문 해석 실패: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
