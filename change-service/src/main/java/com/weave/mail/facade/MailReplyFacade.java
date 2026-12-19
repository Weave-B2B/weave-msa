package com.weave.mail.facade;

import com.weave.mail.entity.ChangeRequestMailReply.Status;
import com.weave.mail.repository.ChangeRequestMailReplyRepository;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 다른 파트가 발송한 고객 회신 메일을 읽는 진입점 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MailReplyFacade {

    private final ChangeRequestMailReplyRepository replyRepository;

    public record SentReply(String messageId, OffsetDateTime sentAt, String body) {}

    /** 요청에 마지막으로 발송한 회신 메일. 본문이 기록되지 않은 발송(이전 발송분)은 건너뛴다 */
    public Optional<SentReply> latestSentReply(UUID changeRequestId) {
        return replyRepository.findAllByChangeRequestIdAndStatusOrderBySentAtDesc(changeRequestId, Status.SENT).stream()
                .filter(reply -> reply.getBody() != null && !reply.getBody().isBlank())
                .findFirst()
                .map(reply -> new SentReply(
                        reply.getGmailMessageId() != null ? reply.getGmailMessageId() : reply.getMailReplyId().toString(),
                        reply.getSentAt(), reply.getBody()));
    }
}
