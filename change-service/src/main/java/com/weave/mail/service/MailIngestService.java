package com.weave.mail.service;

import com.google.api.services.gmail.model.Message;
import com.weave.changerequest.dto.ExternalMailIntakeResult;
import com.weave.changerequest.dto.ExternalMailSource;
import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.facade.Agent1Facade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.mail.client.GmailApiClient;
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
 * 메시지 1건 수집: 발신자 규칙 확인 → 원문 등록(새 CR 또는 회신) → Agent 1 분해 요청.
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

    public enum Outcome { COLLECTED, COLLECTED_NO_BASELINE, DUPLICATE, NOT_FOUND, SENDER_NOT_ALLOWED, EMPTY, FAILED }

    private final GmailApiClient gmailApiClient;
    private final MailMessageParser parser;
    private final MailSenderRuleRepository senderRuleRepository;
    private final ExternalMailIntakeFacade intakeFacade;
    private final Agent1Facade agent1Facade;
    private final MailAttachmentStore attachmentStore;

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
