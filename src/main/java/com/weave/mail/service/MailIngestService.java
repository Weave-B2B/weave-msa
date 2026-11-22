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
import com.weave.mail.repository.MailSenderRuleRepository;
import java.util.Optional;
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
    public enum Outcome { COLLECTED, COLLECTED_NO_BASELINE, DUPLICATE, NOT_FOUND, SENDER_NOT_ALLOWED, EMPTY, FAILED }

    private final GmailApiClient gmailApiClient;
    private final MailMessageParser parser;
    private final MailSenderRuleRepository senderRuleRepository;
    private final ExternalMailIntakeFacade intakeFacade;
    private final Agent1Facade agent1Facade;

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

        ExternalMailIntakeResult result = intakeFacade.register(rule.get().getProjectId(),
                connection.getCompanyMemberId(),
                new ExternalMailSource(CHANNEL, mail.messageId(), mail.threadId(), mail.subject(), text,
                        mail.fromHeader(), mail.toHeader(), mail.receivedAt()));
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
