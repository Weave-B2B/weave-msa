package com.weave.mail.service;

import com.google.api.services.gmail.model.Message;
import com.weave.changerequest.dto.ExternalMailIntakeResult;
import com.weave.changerequest.dto.ExternalMailSource;
import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.facade.Agent1Facade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.MailIntentClient;
import com.weave.mail.dto.MailIntent;
import com.weave.mail.dto.ParsedMail;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailSenderRule;
import com.weave.mail.integration.MailAttachmentStore;
import com.weave.mail.repository.MailSenderRuleRepository;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 메시지 1건 수집: 발신자 규칙 확인 → 원문 등록(새 CR 또는 회신) → 의도 분류(#85) → Agent 1 분해 요청.
 * 의도 분류는 새 CR과 제외(DISMISSED)된 CR의 회신에만 한다. 진행 중인 CR의 회신은 바로 분해한다.
 * 메시지마다 별도 트랜잭션이라 한 건이 실패해도 앞서 수집한 건은 남는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailIngestService {

    public static final String CHANNEL = "GMAIL_AUTO";

    /** COLLECTED_NO_BASELINE: 원문만 저장(기준선 등록 후 분석), FAILED: 재시도해도 안 되는 업무 오류로 건너뜀 */
    /** Gmail 첨부 한도 */
    static final long MAX_ATTACHMENT_BYTES = 25L * 1024 * 1024;

    /** DISMISSED: 변경요청 아님(CR은 제외 상태로 남음), REVIEW_REQUIRED: 분류 확신 낮음·실패 — 사람이 판단 */
    public enum Outcome { COLLECTED, COLLECTED_NO_BASELINE, DISMISSED, REVIEW_REQUIRED, DUPLICATE, NOT_FOUND,
        SENDER_NOT_ALLOWED, EMPTY, FAILED }

    private final GmailApiClient gmailApiClient;
    private final MailMessageParser parser;
    private final MailSenderRuleRepository senderRuleRepository;
    private final ExternalMailIntakeFacade intakeFacade;
    private final Agent1Facade agent1Facade;
    private final MailAttachmentStore attachmentStore;
    private final MailIntentClient intentClient;
    private final CompanyMailPolicy policies;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Outcome ingest(MailConnection connection, String refreshToken, String messageId) {
        if (intakeFacade.isAlreadyCollected(messageId)) {
            return Outcome.DUPLICATE;
        }
        Message message = gmailApiClient.getMessage(refreshToken, messageId);
        if (message == null) {
            return Outcome.NOT_FOUND;
        }
        ParsedMail mail = parser.parse(message);
        Optional<MailSenderRule> rule = mail.fromEmail() == null ? Optional.empty()
                : senderRuleRepository.findByMailConnection_MailConnectionIdAndSenderEmailAndEnabledTrue(
                        connection.getMailConnectionId(), mail.fromEmail());
        if (rule.isEmpty()) {
            return Outcome.SENDER_NOT_ALLOWED;
        }
        String text = StringUtils.hasText(mail.bodyText()) ? mail.bodyText() : mail.subject();
        if (!StringUtils.hasText(text)) {
            return Outcome.EMPTY;
        }

        UUID projectId = rule.get().getProjectId();
        List<UUID> attachments = storeAttachments(connection, refreshToken, projectId, mail);
        ExternalMailIntakeResult result = intakeFacade.register(projectId,
                connection.getCompanyMemberId(),
                new ExternalMailSource(CHANNEL, mail.messageId(), mail.threadId(), mail.subject(), text,
                        mail.fromHeader(), mail.toHeader(), mail.receivedAt(), attachments));

        var intent = classify(mail, text, result, projectId, connection.getCompanyMemberId());
        intakeFacade.recordMailMasking(result, intent.maskingStatus(), intent.maskedBody());
        if (!result.reply() || intakeFacade.isDismissed(result.changeRequestId()) || intent.reviewRequired()) {
            String status = intakeFacade.applyIntake(result.changeRequestId(), intent.intent(), intent.confidence(),
                    intent.reason(), intent.reviewRequired(), intent.maskingStatus());
            if (ExternalMailIntakeFacade.DISMISSED.equals(status)) {
                log.info("[Gmail] 변경요청 아님 → DISMISSED. changeRequestId={}, intent={}",
                        result.changeRequestId(), intent.intent());
                return Outcome.DISMISSED;
            }
            if (intent.reviewRequired() || intent.intent() == null) {
                log.info("[Gmail] 분류 검토 필요. changeRequestId={}, reason={}", result.changeRequestId(), intent.reason());
                return Outcome.REVIEW_REQUIRED;
            }
        }
        if (result.reviewVersionId() == null) {
            intakeFacade.markNeedsReanalysis(result.changeRequestId());
            log.info("[Gmail] 수집(기준선 없음 — 분석 보류). changeRequestId={}", result.changeRequestId());
            return Outcome.COLLECTED_NO_BASELINE;
        }
        requestDecomposition(connection, result);
        log.info("[Gmail] 수집. changeRequestId={}, reply={}, mailConnectionId={}",
                result.changeRequestId(), result.reply(), connection.getMailConnectionId());
        return Outcome.COLLECTED;
    }

    /**
     * 첨부파일을 문서함에 저장한다. 한 파일이 실패해도 메일 수집은 계속한다 (원문이 우선).
     * 같은 내용의 파일은 문서함에 한 번만 저장되고, 원문에는 중복 없이 연결된다.
     */
    private List<UUID> storeAttachments(MailConnection connection, String refreshToken, UUID projectId,
                                        ParsedMail mail) {
        Set<UUID> stored = new LinkedHashSet<>();
        for (ParsedMail.Attachment attachment : mail.attachments()) {
            try {
                byte[] content = attachment.attachmentId() != null
                        ? gmailApiClient.getAttachment(refreshToken, mail.messageId(), attachment.attachmentId())
                        : attachment.data() == null ? null : Base64.getUrlDecoder().decode(attachment.data());
                if (content == null || content.length == 0 || content.length > MAX_ATTACHMENT_BYTES) {
                    log.warn("[Gmail] 첨부 저장 건너뜀(크기). messageId={}, size={}", mail.messageId(),
                            content == null ? 0 : content.length);
                    continue;
                }
                stored.add(attachmentStore.store(projectId, connection.getCompanyMemberId(), attachment.filename(),
                        attachment.mimeType(), content));
            } catch (RuntimeException e) {
                log.warn("[Gmail] 첨부 저장 실패. messageId={}, reason={}", mail.messageId(), e.getMessage());
            }
        }
        return List.copyOf(stored);
    }

    private MailIntent classify(ParsedMail mail, String text, ExternalMailIntakeResult result,
                                UUID projectId, UUID memberId) {
        if (!projectId.equals(result.projectId())) return held("PROJECT_POLICY_REQUIRED");
        if (mail.automated() && !result.reply()) return MailIntent.automated();
        CompanyMailPolicy.Decision policy;
        try {
            policy = policies.resolve(projectId, memberId);
        } catch (RuntimeException ex) {
            return held("POLICY_UNAVAILABLE");
        }
        if (policy.mode() == CompanyMailPolicy.Mode.BLOCK) return held("COMPANY_POLICY_BLOCKED");
        return intentClient.classify(mail.subject(), text, projectId, policy);
    }

    private static MailIntent held(String reason) {
        return new MailIntent(null, null, reason, true, "HELD");
    }

    private void requestDecomposition(MailConnection connection, ExternalMailIntakeResult result) {
        try {
            agent1Facade.requestDecomposition(result.projectId(), result.changeRequestId(), result.reviewVersionId(),
                    connection.getCompanyMemberId());
        } catch (BusinessException e) {
            if (e.getErrorCode() != GlobalErrorCode.CONFLICT) {
                throw e;
            }
            // 같은 검토 버전에 분해가 진행 중 → 원문은 저장하고 재분석 필요로 표시
            intakeFacade.markNeedsReanalysis(result.changeRequestId());
            log.info("[Gmail] 진행 중인 분해가 있어 재분석 필요로 표시. changeRequestId={}", result.changeRequestId());
        }
    }
}
