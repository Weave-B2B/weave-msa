package com.weave.mail.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.mail.dto.SenderRuleRequest;
import com.weave.mail.dto.SenderRuleView;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.MailSenderRuleService;
import com.weave.mail.service.MailSyncService;
import com.weave.mail.service.MailSyncService.SyncSummary;
import com.weave.global.exception.BusinessException;
import com.weave.mail.exception.MailErrorCode;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 내 Gmail 연결의 수집 대상 발신자 관리와 수동 동기화 (#111) */
@RestController
@RequestMapping("/api/v1/mail/gmail")
@RequiredArgsConstructor
public class MailSenderRuleController {

    private final MailSenderRuleService ruleService;
    private final MailSyncService syncService;
    private final MailConnectionRepository connectionRepository;

    @GetMapping("/sender-rules")
    public ResponseEntity<List<SenderRuleView>> list(CurrentMember member) {
        return ResponseEntity.ok(ruleService.list(member.companyMemberId()));
    }

    @PostMapping("/sender-rules")
    public ResponseEntity<SenderRuleView> add(CurrentMember member, @Valid @RequestBody SenderRuleRequest request) {
        return ResponseEntity.ok(ruleService.add(member.companyMemberId(), request));
    }

    /** 규칙을 끈다 (이미 수집한 원문은 그대로) */
    @DeleteMapping("/sender-rules/{ruleId}")
    public ResponseEntity<Void> disable(CurrentMember member, @PathVariable("ruleId") UUID ruleId) {
        ruleService.disable(member.companyMemberId(), ruleId);
        return ResponseEntity.noContent().build();
    }

    /**
     * 지금 동기화 (Pub/Sub 없는 로컬 확인·누락 보정용).
     * sinceDays를 주면 최근 N일(1~30) 메일을 다시 훑는다 — 발신자 규칙 등록 전에 받은 메일 수집용
     */
    @PostMapping("/sync")
    public ResponseEntity<SyncSummary> sync(CurrentMember member,
                                            @RequestParam(value = "sinceDays", required = false) Integer sinceDays) {
        UUID connectionId = connectionRepository.findByCompanyMemberId(member.companyMemberId())
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND))
                .getMailConnectionId();
        return ResponseEntity.ok(sinceDays == null
                ? syncService.sync(connectionId)
                : syncService.resync(connectionId, sinceDays));
    }
}
