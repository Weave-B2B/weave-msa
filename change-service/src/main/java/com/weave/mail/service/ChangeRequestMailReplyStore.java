package com.weave.mail.service;

import com.weave.global.exception.BusinessException;
import com.weave.mail.entity.ChangeRequestMailReply;
import com.weave.mail.entity.ChangeRequestMailReply.Status;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.ChangeRequestMailReplyRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class ChangeRequestMailReplyStore {

    private final ChangeRequestMailReplyRepository repository;
    private final Clock clock;

    public sealed interface Reservation permits Reservation.Reserved, Reservation.AlreadySent {
        record Reserved(UUID mailReplyId) implements Reservation {}
        record AlreadySent(ChangeRequestMailReply reply) implements Reservation {}
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Reservation reserve(
            UUID projectId,
            UUID changeRequestId,
            UUID senderMemberId,
            String idempotencyKey,
            String recipientEmail,
            String subject
    ) {
        var existing = repository.findForUpdate(changeRequestId, idempotencyKey).orElse(null);
        if (existing != null) {
            if (existing.getStatus() == Status.SENT) {
                return new Reservation.AlreadySent(existing);
            }
            if (existing.getStatus() == Status.SENDING) {
                throw new BusinessException(MailErrorCode.SEND_IN_PROGRESS);
            }
            existing.markRetrySending(recipientEmail, subject);
            repository.saveAndFlush(existing);
            return new Reservation.Reserved(existing.getMailReplyId());
        }

        try {
            var created = ChangeRequestMailReply.startSending(
                    projectId,
                    changeRequestId,
                    senderMemberId,
                    idempotencyKey,
                    recipientEmail,
                    subject,
                    OffsetDateTime.now(clock)
            );
            repository.saveAndFlush(created);
            return new Reservation.Reserved(created.getMailReplyId());
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(MailErrorCode.SEND_IN_PROGRESS);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public OffsetDateTime markSent(UUID mailReplyId, String fromEmail, String messageId, String threadId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        repository.findById(mailReplyId).ifPresent(reply -> {
            reply.markSent(fromEmail, messageId, threadId, now);
            repository.save(reply);
        });
        return now;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordBody(UUID mailReplyId, String body) {
        repository.findById(mailReplyId).ifPresent(reply -> reply.recordBody(body));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(UUID mailReplyId, String errorCode) {
        repository.findById(mailReplyId).ifPresent(reply -> {
            reply.markFailed(errorCode);
            repository.save(reply);
        });
    }
}
